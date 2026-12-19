package dev.dsh.phimc.conference;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.WorldSavePath;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Server owns channel assignment, roster, timers and results. Media is ephemeral and never recorded. */
final class StageServer {
    private static final Map<MinecraftServer,StageServer> SERVERS=new WeakHashMap<>();
    static StageServer of(MinecraftServer server){return SERVERS.computeIfAbsent(server,StageServer::new);}
    static void remove(MinecraftServer server){SERVERS.remove(server);}
    static final int MAX_STAGES=16,MAX_PLAYERS=32,MAX_SUBS=8;
    static final int IDLE=0,COUNTDOWN=1,RUNNING=2,ENDED=3;
    record Result(String name,int score,int acc,int combo,int total){}
    record History(int number,String chart,List<Result> results){}
    static final class Stage {
        final String id;
        UUID source;
        final Set<UUID> roster=new LinkedHashSet<>();
        final Set<UUID> entrants=new LinkedHashSet<>();
        final Map<UUID,Result> results=new HashMap<>();
        final Deque<History> history=new ArrayDeque<>();
        int phase=IDLE,number;
        String chart="";
        long startTick;
        Stage(String id){this.id=id;}
        List<Result> ranked(){return results.values().stream().sorted(Comparator.comparingInt(Result::score).reversed().thenComparing(Comparator.comparingInt(Result::acc).reversed()).thenComparing(Result::name)).toList();}
    }
    private final MinecraftServer server;
    private final Path channelsFile;
    final Map<String,Stage> stages=new LinkedHashMap<>();
    private final Map<UUID,Set<String>> subscriptions=new HashMap<>();
    private final Map<UUID,Rate> rate=new HashMap<>();
    private long tick=0;
    private static final class Rate {
        long window,packetWindow; int video,audio,packets; long bytes;
        boolean accept(int type,int size,long now){
            if(now-window>=20){window=now;video=audio=0;bytes=0;}
            if(++packets>100 && now-packetWindow<20)return false;
            if(now-packetWindow>=20){packetWindow=now;packets=1;}
            if(type==StageWire.VIDEO&&++video>12)return false;
            if(type==StageWire.AUDIO&&++audio>24)return false;
            bytes+=size;return bytes<=425_000;
        }
    }
    private StageServer(MinecraftServer server){
        this.server=server;
        channelsFile=server.getSavePath(WorldSavePath.ROOT).resolve("phimcstage/channels.txt");
        try {if(Files.isRegularFile(channelsFile))for(String id:Files.readAllLines(channelsFile)){
            if(StageMath.channel(id)&&stages.size()<MAX_STAGES){Stage stage=new Stage(id);readHistory(stage);stages.putIfAbsent(id,stage);}
        }}catch(IOException ignored){}
    }
    private void save(){
        try {
            Files.createDirectories(channelsFile.getParent());
            Files.write(channelsFile,new ArrayList<>(stages.keySet()));
        }catch(IOException e){server.getPlayerManager().getPlayerList().stream().filter(p->p.hasPermissionLevel(2)).forEach(p->p.sendMessage(Text.literal("PhiMC Stage: channel save failed"),false));}
    }
    private Path historyFile(Stage s){return channelsFile.getParent().resolve("history-"+s.id+".bin");}
    private void readHistory(Stage s){
        Path file=historyFile(s);if(!Files.isRegularFile(file))return;
        try(var in=new DataInputStream(Files.newInputStream(file))){
            if(in.readInt()!=0x50485331)return;
            int size=in.readUnsignedByte();if(size>12)return;
            for(int i=0;i<size;i++){
                int round=in.readInt();String chart=in.readUTF();
                int n=in.readUnsignedByte();if(n>MAX_PLAYERS)return;List<Result> rows=new ArrayList<>();
                for(int j=0;j<n;j++)rows.add(new Result(in.readUTF(),in.readInt(),in.readInt(),in.readInt(),in.readInt()));
                s.history.addLast(new History(round,chart,List.copyOf(rows)));s.number=Math.max(s.number,round);
            }
        }catch(IOException ignored){}
    }
    private void saveHistory(Stage s){
        Path target=historyFile(s),temp=target.resolveSibling(target.getFileName()+".tmp");
        try{
            Files.createDirectories(target.getParent());
            try(var out=new DataOutputStream(Files.newOutputStream(temp))){
                out.writeInt(0x50485331);out.writeByte(s.history.size());
                for(History h:s.history){
                    out.writeInt(h.number());out.writeUTF(h.chart());out.writeByte(h.results().size());
                    for(Result r:h.results()){out.writeUTF(r.name());out.writeInt(r.score());out.writeInt(r.acc());out.writeInt(r.combo());out.writeInt(r.total());}
                }
            }
            Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);
        }catch(IOException e){server.getPlayerManager().getPlayerList().stream().filter(p->p.hasPermissionLevel(2)).forEach(p->p.sendMessage(Text.literal("PhiMC Stage: history save failed"),false));}
    }
    Stage create(String id){
        if(!StageMath.channel(id))throw new IllegalArgumentException("频道只允许小写字母、数字、_、-（1~24字符）");
        Stage s=stages.get(id);
        if(s==null){if(stages.size()>=MAX_STAGES)throw new IllegalArgumentException("最多16个场馆");stages.put(id,s=new Stage(id));save();}
        return s;
    }
    Stage require(String id){var s=stages.get(id);if(s==null)throw new IllegalArgumentException("场馆不存在："+id);return s;}
    void join(Stage s,ServerPlayerEntity p){
        UUID id=p.getUuid();
        for(Stage other:stages.values())if(other!=s&&(other.roster.contains(id)||((other.phase==RUNNING||other.phase==COUNTDOWN)&&other.entrants.contains(id)))){
            if(other.phase==RUNNING||other.phase==COUNTDOWN)throw new IllegalArgumentException("你已参加正在进行的其他比赛");
            other.roster.remove(id);
        }
        if(s.roster.size()>=MAX_PLAYERS&&!s.roster.contains(id))throw new IllegalArgumentException("参赛名额已满");
        s.roster.add(id);
    }
    void leave(ServerPlayerEntity p){for(Stage s:stages.values())s.roster.remove(p.getUuid());}
    void source(Stage s,ServerPlayerEntity p){
        if(!ServerPlayNetworking.canSend(p,StageWire.Down.ID))throw new IllegalArgumentException("该玩家未安装大会版");
        for(Stage old:stages.values())if(old!=s&&p.getUuid().equals(old.source)){old.source=null;clear(old);}
        clear(s);s.source=p.getUuid();
    }
    void setupRound(Stage s,String chart){
        if(s.phase==RUNNING||s.phase==COUNTDOWN)throw new IllegalArgumentException("请先结束当前轮次");
        if(chart.isBlank()||chart.length()>160)throw new IllegalArgumentException("需要有效谱面ID（最多160字符）");
        s.chart=chart.strip();s.phase=IDLE;s.results.clear();s.entrants.clear();
    }
    void start(Stage s){
        if(s.chart.isBlank())throw new IllegalArgumentException("先设置比赛谱面");
        if(s.phase==RUNNING||s.phase==COUNTDOWN)throw new IllegalArgumentException("轮次已开始");
        s.results.clear();s.entrants.clear();
        for(UUID id:s.roster){var p=server.getPlayerManager().getPlayer(id);if(p!=null&&ServerPlayNetworking.canSend(p,StageWire.Down.ID))s.entrants.add(id);}
        if(s.entrants.isEmpty())throw new IllegalArgumentException("没有在线且安装大会版的参赛者");
        s.number++;s.phase=COUNTDOWN;s.startTick=tick+200;
        sendEntrants(s,StageWire.encode(StageWire.COUNTDOWN,o->{o.writeUTF(s.id);o.writeInt(s.number);o.writeUTF(s.chart);o.writeInt(10);}));
    }
    void end(Stage s){
        if(s.phase!=RUNNING&&s.phase!=COUNTDOWN)throw new IllegalArgumentException("没有进行中的轮次");
        s.phase=ENDED;
        s.history.addFirst(new History(s.number,s.chart,s.ranked()));
        while(s.history.size()>12)s.history.removeLast();
        saveHistory(s);
        sendEntrants(s,StageWire.encode(StageWire.END,o->{o.writeUTF(s.id);o.writeInt(s.number);}));
    }
    void tick(){
        tick++;
        for(Stage s:stages.values())if(s.phase==COUNTDOWN&&tick>=s.startTick){
            s.phase=RUNNING;
            sendEntrants(s,StageWire.encode(StageWire.START,o->{o.writeUTF(s.id);o.writeInt(s.number);o.writeUTF(s.chart);}));
        }
        if(tick%20==0)for(ServerPlayerEntity p:server.getPlayerManager().getPlayerList())if(ServerPlayNetworking.canSend(p,StageWire.Down.ID))status(p);
    }
    void disconnect(ServerPlayerEntity p){
        UUID id=p.getUuid(); subscriptions.remove(id);rate.remove(id);
        for(Stage s:stages.values())if(id.equals(s.source)){s.source=null;clear(s);}
    }
    private void send(ServerPlayerEntity player,byte[] data){if(player!=null&&ServerPlayNetworking.canSend(player,StageWire.Down.ID))ServerPlayNetworking.send(player,new StageWire.Down(data));}
    private void sendEntrants(Stage s,byte[] data){for(UUID id:s.entrants)send(server.getPlayerManager().getPlayer(id),data);}
    private void relay(Stage s,byte[] data,UUID except){
        for(var entry:subscriptions.entrySet())if(entry.getValue().contains(s.id)&&!entry.getKey().equals(except))
            send(server.getPlayerManager().getPlayer(entry.getKey()),data);
    }
    private void clear(Stage s){relay(s,StageWire.encode(StageWire.CLEAR,o->o.writeUTF(s.id)),null);}
    private Stage sourceStage(UUID id){return stages.values().stream().filter(s->id.equals(s.source)).findFirst().orElse(null);}
    void receive(ServerPlayerEntity p,byte[] data){
        if(data==null||data.length==0||data.length>StageWire.MAX_PACKET)return;
        UUID id=p.getUuid();
        int kind=data[0]&255;
        if(!rate.computeIfAbsent(id,k->new Rate()).accept(kind,data.length,tick))return;
        try(var in=StageWire.read(data)){
            int type=in.readUnsignedByte();
            if(type==StageWire.SUBSCRIBE){
                int n=in.readUnsignedByte();if(n>MAX_SUBS)return;
                Set<String> next=new HashSet<>();for(int i=0;i<n;i++){String c=StageWire.str(in,24);if(StageMath.channel(c)&&stages.containsKey(c))next.add(c);}
                if(in.available()!=0)return;
                subscriptions.put(id,next);
                return;
            }
            if(type==StageWire.RESULT){
                String channel=StageWire.str(in,24);int round=in.readInt();
                String chart=StageWire.str(in,160); int score=in.readInt(),acc=in.readInt(),combo=in.readInt(),total=in.readInt();
                boolean auto=in.readBoolean();
                if(in.available()!=0||auto||score<0||score>1_000_000||acc<0||acc>10000||combo<0||total<=0||total>1_000_000||combo>total)return;
                Stage s=stages.get(channel);
                if(s==null||s.phase!=RUNNING||s.number!=round||!s.chart.equals(chart)||!s.entrants.contains(id)||s.results.containsKey(id))return;
                // Client scores are not anti-cheat verified. Reject obviously inconsistent arithmetic.
                long expected=Math.round(900000.0*acc/10000.0+100000.0*combo/total);
                if(Math.abs(expected-score)>100&&!(acc==10000&&score==1_000_000))return;
                s.results.put(id,new Result(p.getName().getString(),score,acc,combo,total));
                return;
            }
            Stage s=sourceStage(id);
            if(s==null)return; // broadcast selection is server-authoritative
            if(type==StageWire.VIDEO){
                byte[] jpeg=StageWire.bytes(in,StageWire.MAX_JPEG);
                if(in.available()!=0||!StageWire.videoSize(jpeg))return;
                relay(s,StageWire.encode(type,o->{o.writeUTF(s.id);StageWire.bytes(o,jpeg);}),id);
            }else if(type==StageWire.AUDIO){
                byte[] pcm=StageWire.bytes(in,StageWire.SAMPLES*2);
                if(in.available()!=0||pcm.length!=StageWire.SAMPLES*2)return;
                relay(s,StageWire.encode(type,o->{o.writeUTF(s.id);StageWire.bytes(o,pcm);}),id);
            }else if(type==StageWire.CLEAR&&in.available()==0)clear(s);
        }catch(IOException|IllegalArgumentException ignored){}
    }
    private String name(UUID id){
        var p=id==null?null:server.getPlayerManager().getPlayer(id);return p==null?"":p.getName().getString();
    }
    private void status(ServerPlayerEntity p){
        UUID id=p.getUuid();String selected="";for(Stage s:stages.values())if(id.equals(s.source))selected=s.id;
        final String ownSource=selected;
        send(p,StageWire.encode(StageWire.STATUS,o->{
            o.writeUTF(ownSource);o.writeByte(stages.size());
            for(Stage s:stages.values()){
                o.writeUTF(s.id);o.writeUTF(name(s.source));o.writeByte(s.phase);o.writeInt(s.number);
                o.writeUTF(s.chart);o.writeInt(s.phase==COUNTDOWN?(int)Math.max(0,(s.startTick-tick+19)/20):0);
                o.writeBoolean(s.roster.contains(id));o.writeInt(s.roster.size());
                var rows=s.ranked();o.writeByte(Math.min(8,rows.size()));
                for(Result r:rows.stream().limit(8).toList()){o.writeUTF(r.name());o.writeInt(r.score());o.writeInt(r.acc());}
            }
        }));
    }
}
