package dev.dsh.phimc.conference;

import dev.dsh.phimc.client.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import java.util.List;
import java.util.Locale;

/** Conference-specific control surface. All commands are still checked at the server. */
final class ConferenceScreen extends Screen {
    private final Screen parent;
    private int selected;
    private String selectedId="";
    private ButtonWidget share,mute,join,previous,next;
    ConferenceScreen(Screen parent){super(Text.literal("PhiMC Conference"));this.parent=parent;}
    private int panelW(){return Math.max(220,Math.min(570,width-24));}
    private int left(){return (width-panelW())/2;}
    private ConferenceClient.Status stage(){
        var list=ConferenceClient.statuses;
        if(list.isEmpty())return null;
        for(int i=0;i<list.size();i++)if(list.get(i).id().equals(selectedId)){selected=i;return list.get(i);}
        selected=Math.max(0,Math.min(list.size()-1,selected));return list.get(selected);
    }
    private void choose(int delta){
        var list=ConferenceClient.statuses;if(list.isEmpty())return;
        selected=Math.floorMod(selected+delta,list.size());selectedId=list.get(selected).id();
    }
    @Override protected void init(){
        int x=left(),w=panelW(),half=(w-6)/2;
        if(client!=null&&client.player!=null&&client.player.hasPermissionLevel(2)) {
            addDrawableChild(ButtonWidget.builder(Text.literal("导演台"),b->{
                var st=stage();client.setScreen(new DirectorScreen(this,st==null?"":st.id()));
            }).dimensions(x+w-65,7,65,20).build());
        }
        share=addDrawableChild(ButtonWidget.builder(Text.literal("共享画面 / 音乐"),b->ConferenceClient.toggleShare()).dimensions(x,34,half,20).build());
        mute=addDrawableChild(ButtonWidget.builder(Text.literal("场馆音响"),b->ConferenceClient.muted=!ConferenceClient.muted).dimensions(x+half+6,34,w-half-6,20).build());
        previous=addDrawableChild(ButtonWidget.builder(Text.literal("‹"),b->choose(-1)).dimensions(x,64,25,20).build());
        next=addDrawableChild(ButtonWidget.builder(Text.literal("›"),b->choose(1)).dimensions(x+w-25,64,25,20).build());
        join=addDrawableChild(ButtonWidget.builder(Text.literal("报名"),b->{var s=stage();if(s!=null)ConferenceClient.command(s.joined()?"leave":"join "+s.id());}).dimensions(x,height-52,half,20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("打开曲库 / 练习"),b->client.setScreen(new SongSelectScreen(true))).dimensions(x+half+6,height-52,w-half-6,20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("复制当前谱面 ID"),b->{
            var session=PhiMCClient.session();if(session!=null&&session.current()!=null)MinecraftClient.getInstance().keyboard.setClipboard(session.current().chartId());
        }).dimensions(x,height-26,half,20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("返回"),b->close()).dimensions(x+half+6,height-26,w-half-6,20).build());
    }
    @Override public void tick(){
        var s=stage();
        share.setMessage(Text.literal(ConferenceClient.share?"直播共享：已授权":"直播共享：关闭"));
        share.active=ConferenceClient.connected();
        mute.setMessage(Text.literal(ConferenceClient.audioUnavailable()?"音频设备不可用":ConferenceClient.muted?"场馆音响：静音":"场馆音响：开启"));
        join.setMessage(Text.literal(s!=null&&s.joined()?"退出报名":"报名选中场馆"));
        join.active=s!=null&&ConferenceClient.connected();
        previous.active=next.active=ConferenceClient.statuses.size()>1;
    }
    private void clipped(DrawContext ctx,String value,int x,int y,int max,int color){
        if(max>5)ctx.drawText(textRenderer,textRenderer.trimToWidth(value,max),x,y,color,false);
    }
    @Override public void render(DrawContext c,int mx,int my,float delta){
        c.fill(0,0,width,height,0xee0b111b);
        int x=left(),w=panelW();
        clipped(c,"PhiMC / CONFERENCE",x,10,w-72,0xff7de7dd);
        clipped(c,ConferenceClient.connected()?"场馆控制 · 1.21.1":"未连接大会服务器",x,22,w,0xff9aafc0);
        var s=stage();
        if(s==null){
            c.drawCenteredTextWithShadow(textRenderer,"等待场馆频道",width/2,70,0xffe9f2f8);
            clipped(c,"裁判：/phimcstage create <频道>",x,94,w,0xff96afbc);
            clipped(c,"对准屏幕或音响 /phimcstage bind <频道>",x,108,w,0xff96afbc);
            clipped(c,"选手同意共享后，才会传输打歌界面与音乐。",x,124,w,0xff96afbc);
        }else{
            String phase=switch(s.phase()){case 1->"倒计时 "+s.countdown()+"s";case 2->"比赛中";case 3->"已结束";default->"候场";};
            c.drawCenteredTextWithShadow(textRenderer,s.id().toUpperCase(Locale.ROOT)+"  ·  "+phase,width/2,69,0xffe8f8fc);
            int row=89;
            if(height-row>62){
                c.fill(x,row,x+w,row+38,0xff182535);
                clipped(c,"直播选手  "+(s.source().isEmpty()?"未选择":s.source()),x+7,row+5,w-14,0xffbce9e5);
                clipped(c,"第 "+s.round()+" 轮 · "+s.roster()+" 人报名",x+7,row+17,w-14,0xffd7e1ea);
                clipped(c,s.chart().isEmpty()?"未指定比赛谱面":s.chart(),x+7,row+28,w-14,0xff9faec3);
                row+=44;
            }
            if(row+12<height-58){c.drawText(textRenderer,"本轮成绩 / 客户端上报",x,row,0xff7de7dd,false);row+=14;}
            int n=1;for(var result:s.rows()){
                if(row+17>=height-57)break;
                c.fill(x,row,x+w,row+16,n%2==1?0xff182535:0xff111d2a);
                clipped(c,n+". "+result.player(),x+5,row+4,w/2-7,0xffedf5ff);
                String score=String.format(Locale.ROOT,"%07d  %.2f%%",result.score(),result.acc()/100.0);
                c.drawText(textRenderer,score,x+w-6-textRenderer.getWidth(score),row+4,0xffaeebe6,false);
                row+=18;n++;
            }
            if(s.rows().isEmpty()&&row+10<height-57)clipped(c,"暂无已提交成绩",x,row,w,0xff9aafc0);
        }
        super.render(c,mx,my,delta);
        if(height>=230){
            String info=ConferenceClient.roundMessage();
            if(info.isEmpty())info=ConferenceClient.share?"当前共享频道："+(ConferenceClient.source.isEmpty()?"尚未分配":ConferenceClient.source):"默认不共享；F8 打开控制台，V 进入曲库";
            clipped(c,info,x,height-65,w,0xff92b8c6);
        }
    }
    @Override public boolean shouldPause(){return false;}
    @Override public void close(){if(client!=null)client.setScreen(parent);}
}
