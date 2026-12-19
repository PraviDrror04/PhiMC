package dev.dsh.phimc.conference;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import java.util.*;
import static net.minecraft.server.command.CommandManager.*;

final class StageCommands {
    private StageCommands(){}
    private interface Action {String run(CommandContext<ServerCommandSource> c)throws CommandSyntaxException;}
    private static int run(CommandContext<ServerCommandSource> c,Action a)throws CommandSyntaxException{
        try{String response=a.run(c);c.getSource().sendFeedback(()->Text.literal(response),false);return 1;}
        catch(IllegalArgumentException e){c.getSource().sendError(Text.literal(e.getMessage()));return 0;}
    }
    private static StageServer hub(CommandContext<ServerCommandSource> c){return StageServer.of(c.getSource().getServer());}
    private static StageServer.Stage stage(CommandContext<ServerCommandSource> c){return hub(c).require(StringArgumentType.getString(c,"channel"));}
    static void register(CommandDispatcher<ServerCommandSource> d){
        d.register(literal("phimcstage")
            .then(literal("join").then(argument("channel",StringArgumentType.word()).executes(c->run(c,x->{hub(x).join(stage(x),x.getSource().getPlayerOrThrow());return "已加入 "+stage(x).id;}))))
            .then(literal("leave").executes(c->run(c,x->{hub(x).leave(x.getSource().getPlayerOrThrow());return "已退出报名";})))
            .then(literal("board").then(argument("channel",StringArgumentType.word()).executes(c->run(c,x->board(stage(x))))))
            .then(literal("history").then(argument("channel",StringArgumentType.word()).executes(c->run(c,x->history(stage(x))))))
            .then(literal("create").requires(s->s.hasPermissionLevel(2)).then(argument("channel",StringArgumentType.word()).executes(c->run(c,x->"场馆："+hub(x).create(StringArgumentType.getString(x,"channel")).id))))
            .then(literal("bind").requires(s->s.hasPermissionLevel(2)).then(argument("channel",StringArgumentType.word()).executes(c->run(c,x->bind(x.getSource().getPlayerOrThrow(),stage(x).id)))))
            .then(literal("unbind").requires(s->s.hasPermissionLevel(2)).executes(c->run(c,x->{target(x.getSource().getPlayerOrThrow()).unlink();return "已解绑目标方块";})))
            .then(literal("gain").requires(s->s.hasPermissionLevel(2)).then(argument("gain",FloatArgumentType.floatArg(0,2)).executes(c->run(c,x->{var e=target(x.getSource().getPlayerOrThrow());if(!e.speaker())throw new IllegalArgumentException("请对准音响");e.setGain(FloatArgumentType.getFloat(x,"gain"));return "音响音量已更新";}))))
            .then(literal("source").requires(s->s.hasPermissionLevel(2)).then(argument("channel",StringArgumentType.word()).then(argument("player",EntityArgumentType.player()).executes(c->run(c,x->{hub(x).source(stage(x),EntityArgumentType.getPlayer(x,"player"));return "已设置直播选手（对方仍需主动开启共享）";})))))
            .then(literal("round").requires(s->s.hasPermissionLevel(2)).then(argument("channel",StringArgumentType.word()).then(argument("chart",StringArgumentType.greedyString()).executes(c->run(c,x->{hub(x).setupRound(stage(x),StringArgumentType.getString(x,"chart"));return "已设置比赛谱面："+stage(x).chart;})))))
            .then(literal("start").requires(s->s.hasPermissionLevel(2)).then(argument("channel",StringArgumentType.word()).executes(c->run(c,x->{hub(x).start(stage(x));return "10 秒后开始比赛";}))))
            .then(literal("end").requires(s->s.hasPermissionLevel(2)).then(argument("channel",StringArgumentType.word()).executes(c->run(c,x->{hub(x).end(stage(x));return board(stage(x));}))))
        );
    }
    private static String board(StageServer.Stage s){
        StringBuilder b=new StringBuilder("场馆 "+s.id+" · 第 "+s.number+" 轮 · "+s.chart);
        int i=0;for(var r:s.ranked())b.append("\n").append(++i).append(". ").append(r.name()).append("  ").append(r.score()).append("  ").append(String.format(Locale.ROOT,"%.2f%%",r.acc()/100.0));
        if(i==0)b.append("\n暂无成绩");return b.toString();
    }
    private static String history(StageServer.Stage s){
        StringBuilder b=new StringBuilder("场馆 "+s.id+" · 最近结束的轮次");
        for(var h:s.history){b.append("\n#").append(h.number()).append(" ").append(h.chart());int i=0;for(var r:h.results())b.append("\n  ").append(++i).append(". ").append(r.name()).append(" ").append(r.score());}
        return b.toString();
    }
    private static StageEndpoint target(ServerPlayerEntity p){
        if(p.raycast(6,1,false) instanceof BlockHitResult hit&&hit.getType()==HitResult.Type.BLOCK
                &&p.getWorld().getBlockEntity(hit.getBlockPos()) instanceof StageEndpoint endpoint)return endpoint;
        throw new IllegalArgumentException("请在 6 格内对准大会屏幕或音响");
    }
    /** Flood-fill same-facing coplanar tiles. Reject holes and excessive sizes before editing anything. */
    private static String bind(ServerPlayerEntity p,String channel){
        return bindEndpoint(p.getServerWorld(),target(p),channel);
    }
    static String bindEndpoint(ServerWorld world,StageEndpoint target,String channel){
        if(target.speaker()){target.link(channel,0,0,1,1);return "音响已连接 "+channel;}
        Direction facing=target.facing(),right=facing.rotateYCounterclockwise();
        BlockPos origin=target.getPos();
        Map<BlockPos,StageEndpoint> found=new HashMap<>();Set<BlockPos> seen=new HashSet<>();
        ArrayDeque<BlockPos> queue=new ArrayDeque<>();queue.add(origin);
        while(!queue.isEmpty()){
            BlockPos pos=queue.remove();if(!seen.add(pos))continue;
            if(!world.isChunkLoaded(pos.getX()>>4,pos.getZ()>>4))continue;
            if(!(world.getBlockEntity(pos) instanceof StageEndpoint e)||e.speaker()||e.facing()!=facing)continue;
            found.put(pos,e);if(found.size()>StageMath.MAX_WIDTH*StageMath.MAX_HEIGHT)throw new IllegalArgumentException("屏幕最大 16×9");
            queue.add(pos.offset(right));queue.add(pos.offset(right.getOpposite()));queue.add(pos.up());queue.add(pos.down());
        }
        int x0=0,x1=0,y0=0,y1=0;
        for(BlockPos pos:found.keySet()){int x=localX(origin,pos,right),y=pos.getY()-origin.getY();x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);}
        int w=x1-x0+1,h=y1-y0+1;
        if(w>StageMath.MAX_WIDTH||h>StageMath.MAX_HEIGHT||found.size()!=w*h)throw new IllegalArgumentException("拼接屏必须是无缺口的矩形，且最大 16×9");
        for(var entry:found.entrySet()){BlockPos pos=entry.getKey();entry.getValue().link(channel,localX(origin,pos,right)-x0,y1-(pos.getY()-origin.getY()),w,h);}
        return "已连接 "+w+"×"+h+" 拼接屏 → "+channel;
    }
    private static int localX(BlockPos origin,BlockPos p,Direction right){return (p.getX()-origin.getX())*right.getOffsetX()+(p.getZ()-origin.getZ())*right.getOffsetZ();}
}
