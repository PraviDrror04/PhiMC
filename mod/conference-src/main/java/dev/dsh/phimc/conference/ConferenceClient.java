package dev.dsh.phimc.conference;

import dev.dsh.phimc.PhiMC;
import dev.dsh.phimc.client.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.texture.*;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.*;
import net.minecraft.world.RaycastContext;
import org.lwjgl.glfw.GLFW;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ConferenceClient implements ClientModInitializer {
    record Row(String player,int score,int acc){}
    record Status(String id,String source,int phase,int round,String chart,int countdown,boolean joined,int roster,List<Row> rows){}
    private record Endpoint(StageEndpoint block,long seen){}
    private static final Map<BlockPos,Endpoint> endpoints=new HashMap<>();
    private static final Map<String,LiveTexture> textures=new HashMap<>();
    private static final StageMixer MIXER=new StageMixer();
    private static final AtomicBoolean encoding=new AtomicBoolean();
    private static final ExecutorService ENCODER=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"phimcstage-image-encoder");t.setDaemon(true);return t;});
    private record LiveTexture(Identifier id,NativeImageBackedTexture texture,long seen){}
    static List<Status> statuses=List.of();
    static String source="";
    static boolean share=false, muted=false;
    private static long lastCapture,lastSub, nextSample=-1, generation;
    private static boolean wasSending=false;
    private static Object world;
    private static String activeChannel="",activeChart="";
    private static int activeRound;
    private static boolean roundPlaying;
    private static long countdownUntil;
    private static String roundMessage="";

    private static Set<String> subscribed=Set.of();
    @Override public void onInitializeClient(){
        PhiMC.conferenceMode=true;
        // Same engine/curve library as the regular player. No survival economy in conference.
        new PhiMCLiteClient().onInitializeClient();
        BlockEntityRendererRegistry.register(ConferenceMod.ENDPOINT,StageRenderer::new);
        StageEndpoint.installClientSink(e->endpoints.put(e.getPos().toImmutable(),new Endpoint(e,System.nanoTime())));
        ClientPlayNetworking.registerGlobalReceiver(StageWire.Down.ID,(packet,context)->receive(packet.data()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->reset());
        KeyBinding dashboard=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.phimcstage.control",
                InputUtil.Type.KEYSYM,GLFW.GLFW_KEY_F8,"category.phimcstage"));
        ClientTickEvents.END_CLIENT_TICK.register(client->{
            while(dashboard.wasPressed()){
                if(!(client.currentScreen instanceof PlayScreen))client.setScreen(new ConferenceScreen(client.currentScreen));
            }
            tick(client);
        });
        // Only the actual PlayScreen may be captured. Never capture desktops, chat, menus or other screens.
        ScreenEvents.AFTER_INIT.register((client,screen,w,h)->{
            if(screen instanceof PlayScreen){
                ScreenKeyboardEvents.allowKeyPress(screen).register((s,key,scan,mods)->{
                    if(key==GLFW.GLFW_KEY_F9){share=false;stopSending();return false;}
                    return true;
                });
                ScreenKeyboardEvents.allowKeyRelease(screen).register((s,key,scan,mods)->key!=GLFW.GLFW_KEY_F9);
                ScreenEvents.afterRender(screen).register((s,ctx,x,y,delta)->{
                    hud(ctx,s.width,s.height);ctx.draw();capture(client);
                });
            }
        });
        HudRenderCallback.EVENT.register((ctx,tick)->{
            var mc=MinecraftClient.getInstance();
            long left=countdownUntil-System.nanoTime();
            if(left>0&&mc.currentScreen==null){
                int w=mc.getWindow().getScaledWidth();
                String message="ROUND "+activeRound+"  ·  "+Math.max(1,(left+999_999_999L)/1_000_000_000L)+"s";
                int half=mc.textRenderer.getWidth(message)/2+9;
                ctx.fill(w/2-half,7,w/2+half,25,0xdd132332);
                ctx.drawCenteredTextWithShadow(mc.textRenderer,message,w/2,12,0xff7de7dd);
            }
        });
    }
    static void toggleShare(){share=!share;if(!share)stopSending();}
    static boolean connected(){return ClientPlayNetworking.canSend(StageWire.Up.ID);}
    static String roundMessage(){return countdownUntil>System.nanoTime()?"比赛将在 "+Math.max(1,(countdownUntil-System.nanoTime()+999_999_999L)/1_000_000_000L)+" 秒后开始":roundMessage;}
    static boolean audioUnavailable(){return MIXER.unavailable();}
    static void command(String cmd){
        var m=MinecraftClient.getInstance();
        if(m.getNetworkHandler()!=null)m.getNetworkHandler().sendChatCommand("phimcstage "+cmd);
    }
    private static void send(int type,StageWire.Write writer){
        if(connected())ClientPlayNetworking.send(new StageWire.Up(StageWire.encode(type,writer)));
    }
    private static void reset(){
        generation++;world=null;endpoints.clear();source="";statuses=List.of();subscribed=Set.of();
        share=false;wasSending=false;nextSample=-1;roundPlaying=false;activeChannel="";roundMessage="";countdownUntil=0;
        for(String id:new ArrayList<>(textures.keySet()))clear(id);MIXER.reset();
    }
    private static void clear(String id){
        var old=textures.remove(id);if(old!=null)MinecraftClient.getInstance().getTextureManager().destroyTexture(old.id());
        MIXER.clear(id);
    }
    static Identifier texture(String id){var tex=textures.get(id);return tex!=null&&System.nanoTime()-tex.seen()<2_000_000_000L?tex.id():null;}
    private static void receive(byte[] data){
        try(var in=StageWire.read(data)){
            int type=in.readUnsignedByte();
            if(type==StageWire.STATUS){
                String src=StageWire.str(in,24);int count=in.readUnsignedByte();if(count>16)return;
                ArrayList<Status> list=new ArrayList<>();
                for(int i=0;i<count;i++){
                    String id=StageWire.str(in,24),name=StageWire.str(in,64);int phase=in.readUnsignedByte(),round=in.readInt();
                    String chart=StageWire.str(in,160);int countdown=in.readInt();boolean joined=in.readBoolean();int roster=in.readInt();
                    int n=in.readUnsignedByte();if(n>8)return;ArrayList<Row> rows=new ArrayList<>();
                    for(int j=0;j<n;j++)rows.add(new Row(StageWire.str(in,64),in.readInt(),in.readInt()));
                    list.add(new Status(id,name,phase,round,chart,countdown,joined,roster,List.copyOf(rows)));
                }
                if(!src.equals(source)){stopSending();generation++;}source=src;statuses=List.copyOf(list);
            }else if(type==StageWire.VIDEO){
                String id=StageWire.str(in,24);byte[] jpeg=StageWire.bytes(in,StageWire.MAX_JPEG);
                if(!subscribed.contains(id)||!StageWire.videoSize(jpeg))return;
                // Image header is validated before native decode. Shared texture reused per channel, not per tile.
                NativeImage image=NativeImage.read(jpeg);if(image.getWidth()!=480||image.getHeight()!=270){image.close();return;}
                LiveTexture old=textures.get(id);
                if(old==null){
                    var tex=new NativeImageBackedTexture(image);Identifier key=Identifier.of("phimcstage","video/"+id);
                    MinecraftClient.getInstance().getTextureManager().registerTexture(key,tex);
                    textures.put(id,new LiveTexture(key,tex,System.nanoTime()));
                }else{
                    old.texture().setImage(image);old.texture().upload();
                    textures.put(id,new LiveTexture(old.id(),old.texture(),System.nanoTime()));
                }
            }else if(type==StageWire.AUDIO){
                String id=StageWire.str(in,24);byte[] pcm=StageWire.bytes(in,StageWire.SAMPLES*2);
                if(!muted&&subscribed.contains(id))MIXER.audio(id,pcm);
            }else if(type==StageWire.CLEAR){clear(StageWire.str(in,24));}
            else if(type==StageWire.COUNTDOWN){
                activeChannel=StageWire.str(in,24);activeRound=in.readInt();activeChart=StageWire.str(in,160);
                countdownUntil=System.nanoTime()+in.readInt()*1_000_000_000L;
                roundMessage="等待比赛";roundPlaying=false;notice("PhiMC 大会 · "+roundMessage());
            }else if(type==StageWire.START){
                String channel=StageWire.str(in,24);int round=in.readInt();String chart=StageWire.str(in,160);
                startRound(channel,round,chart);
            }else if(type==StageWire.END){
                String id=StageWire.str(in,24);int number=in.readInt();
                if(activeChannel.equals(id)&&activeRound==number){roundPlaying=false;countdownUntil=0;roundMessage="第 "+number+" 轮已结束";}
            }
        }catch(Exception ignored){}
    }
    private static void notice(String text){var p=MinecraftClient.getInstance().player;if(p!=null)p.sendMessage(Text.literal(text),false);}
    private static void startRound(String channel,int round,String chart){
        countdownUntil=0;roundPlaying=false;
        var client=MinecraftClient.getInstance();var session=PhiMCClient.session();
        activeChannel=channel;activeRound=round;activeChart=chart;
        if(session==null||session.playing()){roundMessage="选手忙碌，未开始";notice(roundMessage);return;}
        session.rescan();
        int index=-1;for(int i=0;i<session.songs().size();i++)if(session.songs().get(i).chartId().equals(chart)){index=i;break;}
        if(index<0){roundMessage="缺少比赛谱面："+chart;notice(roundMessage);return;}
        if(!session.start(index)){roundMessage="比赛谱面加载失败";notice(roundMessage);return;}
        // Force manual play for this round, leave the user's persistent setting alone.
        session.conferenceManualPlay();roundPlaying=true;roundMessage="第 "+round+" 轮 · 比赛中";
        client.setScreen(new PlayScreen(session,true));
    }
    private static void tick(MinecraftClient m){
        if(m.world==null||m.player==null){if(world!=null)reset();return;}
        if(world!=m.world){endpoints.clear();subscribed=Set.of();for(String id:new ArrayList<>(textures.keySet()))clear(id);MIXER.reset();world=m.world;}
        long now=System.nanoTime();
        endpoints.values().removeIf(e->e.block().isRemoved()||e.block().getWorld()!=m.world||now-e.seen()>1_500_000_000L);
        Map<String,Double> nearest=new HashMap<>();Map<String,StageMath.Stereo> sum=new HashMap<>();
        Vec3d listener=m.gameRenderer.getCamera().getPos();
        double yaw=Math.toRadians(m.gameRenderer.getCamera().getYaw());
        double rx=-Math.cos(yaw),rz=-Math.sin(yaw);
        List<Endpoint> near=endpoints.values().stream()
                .sorted(Comparator.comparingDouble(e->Vec3d.ofCenter(e.block().getPos()).squaredDistanceTo(listener)))
                .limit(192).toList();
        int sounding=0;
        for(Endpoint ref:near){
            StageEndpoint e=ref.block();String id=e.channel();if(id.isEmpty())continue;
            Vec3d location=Vec3d.ofCenter(e.getPos());Vec3d diff=location.subtract(listener);
            double dist=diff.length();if(dist>(e.speaker()?StageMath.RANGE:96))continue;
            nearest.merge(id,dist,Math::min);
            if(!e.speaker()||muted||source.equals(id)||sounding++>=32)continue;
            var facing=e.facing();
            double front=dist<0.01?1:-(diff.x*facing.getOffsetX()+diff.z*facing.getOffsetZ())/dist;
            Vec3d frontPos=location.add(facing.getOffsetX()*0.51,0,facing.getOffsetZ()*0.51);
            var hit=m.world.raycast(new RaycastContext(listener,frontPos,RaycastContext.ShapeType.COLLIDER,RaycastContext.FluidHandling.NONE,m.player));
            boolean blocked=hit.getType()!=HitResult.Type.MISS&&!hit.getBlockPos().equals(e.getPos());
            var gain=StageMath.speaker(diff.x,diff.y,diff.z,rx,rz,e.gain(),front,blocked);
            sum.merge(id,gain,(a,b)->new StageMath.Stereo(Math.min(1,a.left()+b.left()),Math.min(1,a.right()+b.right())));
        }
        Set<String> next=new LinkedHashSet<>();nearest.entrySet().stream().sorted(Map.Entry.comparingByValue()).limit(8).forEach(e->next.add(e.getKey()));
        sum.keySet().retainAll(next);MIXER.gains(sum);
        if(!next.equals(subscribed)||now-lastSub>1_000_000_000L){
            subscribed=Set.copyOf(next);lastSub=now;
            send(StageWire.SUBSCRIBE,o->{o.writeByte(next.size());for(String c:next)o.writeUTF(c);});
        }
        for(String id:new ArrayList<>(textures.keySet()))if(!subscribed.contains(id)||now-textures.get(id).seen()>3_000_000_000L)clear(id);
        Session s=PhiMCClient.session();
        boolean live=share&&!source.isEmpty()&&connected()&&m.currentScreen instanceof PlayScreen&&s!=null&&(s.playing()||s.finished());
        if(!live){if(wasSending)stopSending();}else{
            wasSending=true;
            double pos=s.conferenceAudioPosition();
            if(pos<0){nextSample=-1;}
            else{
                long current=(long)(pos*StageWire.RATE);
                if(nextSample<0||current<nextSample||current-nextSample>StageWire.RATE/4)nextSample=Math.max(0,current-StageWire.SAMPLES);
                for(int n=0;n<3&&nextSample+StageWire.SAMPLES<=current;n++){
                    byte[] pcm=s.conferenceAudio(nextSample,StageWire.SAMPLES);
                    nextSample+=StageWire.SAMPLES;
                    if(pcm.length==StageWire.SAMPLES*2)send(StageWire.AUDIO,o->StageWire.bytes(o,pcm));
                }
            }
        }
        if(roundPlaying&&s!=null){
            if(s.finished()&&s.engine()!=null&&s.current()!=null&&activeChart.equals(s.current().chartId())){
                var e=s.engine();
                send(StageWire.RESULT,o->{o.writeUTF(activeChannel);o.writeInt(activeRound);o.writeUTF(activeChart);o.writeInt(e.score());o.writeInt((int)Math.round(e.accuracy()*10000));o.writeInt(e.maxCombo());o.writeInt(e.total());o.writeBoolean(s.autoplay());});
                roundPlaying=false;roundMessage="第 "+activeRound+" 轮 · 成绩已提交（待裁判核验）";
            }else if(!s.playing()||s.current()==null||!activeChart.equals(s.current().chartId())){roundPlaying=false;roundMessage="已退出本轮";}
        }
    }
    private static void stopSending(){
        if(wasSending&&connected())send(StageWire.CLEAR,o->{});
        wasSending=false;nextSample=-1;generation++;
    }
    private static void capture(MinecraftClient client){
        long now=System.nanoTime();
        if(!share||source.isEmpty()||!connected()||!(client.currentScreen instanceof PlayScreen)||now-lastCapture<100_000_000L||!encoding.compareAndSet(false,true))return;
        Session session=PhiMCClient.session();
        if(session==null||(!session.playing()&&!session.finished())){encoding.set(false);return;}
        lastCapture=now;
        long version=generation;String assigned=source;
        BufferedImage image=new BufferedImage(480,270,BufferedImage.TYPE_INT_RGB);
        try(NativeImage screenshot=ScreenshotRecorder.takeScreenshot(client.getFramebuffer())){
            // Letterbox rather than stretch non-16:9 game windows.
            double scale=Math.min(480.0/screenshot.getWidth(),270.0/screenshot.getHeight());
            int w=Math.max(1,(int)(screenshot.getWidth()*scale)),h=Math.max(1,(int)(screenshot.getHeight()*scale)),ox=(480-w)/2,oy=(270-h)/2;
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                int abgr=screenshot.getColor(Math.min(screenshot.getWidth()-1,x*screenshot.getWidth()/w),Math.min(screenshot.getHeight()-1,y*screenshot.getHeight()/h));
                int rgb=((abgr&255)<<16)|(abgr&0xff00)|((abgr>>>16)&255);
                image.setRGB(x+ox,y+oy,rgb);
            }
        }catch(Exception e){encoding.set(false);return;}
        ENCODER.execute(()->{
            try{
                byte[] jpeg=jpeg(image);
                if(jpeg!=null)client.execute(()->{
                    if(version==generation&&share&&assigned.equals(source)&&client.currentScreen instanceof PlayScreen)
                        send(StageWire.VIDEO,o->StageWire.bytes(o,jpeg));
                });
            }catch(Exception ignored){}finally{encoding.set(false);}
        });
    }
    private static byte[] jpeg(BufferedImage image)throws IOException{
        for(float quality:new float[]{0.70f,0.50f,0.32f,0.18f}){
            var bytes=new ByteArrayOutputStream();var writer=ImageIO.getImageWritersByFormatName("jpeg").next();
            try(var output=new MemoryCacheImageOutputStream(bytes)){
                writer.setOutput(output);var p=writer.getDefaultWriteParam();p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);p.setCompressionQuality(quality);
                writer.write(null,new IIOImage(image,null,null),p);output.flush();
            }finally{writer.dispose();}
            byte[] result=bytes.toByteArray();if(StageWire.videoSize(result))return result;
        }
        return null;
    }
    private static void hud(DrawContext c,int w,int h){
        var m=MinecraftClient.getInstance();Session s=PhiMCClient.session();if(s==null||s.engine()==null||s.finished()||s.paused())return;
        int y=h-19;c.fill(0,y,w,h,0xca101722);
        c.fill(0,y,w,y+1,0xff37caca);
        String round=roundPlaying?"ROUND "+activeRound:"PRACTICE";
        String live=share&&!source.isEmpty()?"● LIVE / F9 断流":"共享关闭";
        c.drawText(m.textRenderer,round,6,y+6,0xff9ae5dc,false);
        int titleWidth=w-2*Math.max(m.textRenderer.getWidth(round),m.textRenderer.getWidth(live))-24;
        if(titleWidth>24)c.drawCenteredTextWithShadow(m.textRenderer,m.textRenderer.trimToWidth(s.songTitle(),titleWidth),w/2,y+6,0xfff0f4fa);
        c.drawText(m.textRenderer,live,Math.max(6,w-m.textRenderer.getWidth(live)-6),y+6,share?0xffff8c9f:0xff8290a1,false);
        var chart=s.engine().chart();double progress=StageMath.clamp(s.seconds()/Math.max(0.01,chart.duration),0,1);
        c.fill(0,h-2,(int)(w*progress),h,0xff45d9cf);
    }
}
