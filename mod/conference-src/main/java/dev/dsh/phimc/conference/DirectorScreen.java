package dev.dsh.phimc.conference;

import dev.dsh.phimc.client.PhiMCClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Moderator panel: UI convenience only, server checks operator permission on every action. */
final class DirectorScreen extends Screen {
    private final Screen parent;private final String initial;
    private TextFieldWidget channel,player,chart,gain;
    DirectorScreen(Screen parent,String initial){super(Text.literal("场馆导演台"));this.parent=parent;this.initial=initial;}
    private int left(){return (width-Math.min(width-14,460))/2;}
    private int panel(){return Math.min(width-14,460);}
    private int step(){return Math.min(24,Math.max(16,(height-36)/8));}
    private int buttonH(){return Math.min(20,step()-2);}
    private TextFieldWidget field(String name,int y,String value,int max){
        var f=new TextFieldWidget(textRenderer,left()+70,y,panel()-70,buttonH(),Text.literal(name));
        f.setMaxLength(max);f.setText(value);addDrawableChild(f);return f;
    }
    private void btn(String label,int x,int y,int w,Runnable action){addDrawableChild(ButtonWidget.builder(Text.literal(label),b->action.run()).dimensions(x,y,w,buttonH()).build());}
    private void go(String name){
        String id=channel.getText().strip();
        if(!StageMath.channel(id))return;
        String command=switch(name){
            case "source" -> player.getText().matches("[A-Za-z0-9_]{1,16}")?"source "+id+" "+player.getText():null;
            case "round" -> !chart.getText().isBlank()?"round "+id+" "+chart.getText().replace('\n',' '):null;
            case "gain" -> {
                try{float f=Float.parseFloat(gain.getText());yield Float.isFinite(f)&&f>=0&&f<=2?"gain "+f:null;}catch(NumberFormatException e){yield null;}
            }
            case "unbind" -> "unbind";
            default -> name+" "+id;
        };
        if(command!=null)ConferenceClient.command(command);
    }
    @Override protected void init(){
        int x=left(),w=panel(),cell=(w-8)/3;
        channel=field("频道",25,initial.isBlank()?"main":initial,24);
        player=field("直播选手",25+step(),"",16);
        var s=PhiMCClient.session();
        chart=field("比赛谱面",25+step()*2,s!=null&&s.current()!=null?s.current().chartId():"",160);
        gain=field("音响增益",25+step()*3,"1.0",8);
        btn("创建频道",x,25+step()*4,cell,()->go("create"));
        btn("绑定目标方块",x+cell+4,25+step()*4,cell,()->go("bind"));
        btn("设置音响增益",x+2*(cell+4),25+step()*4,cell,()->go("gain"));
        btn("指定直播选手",x,25+step()*5,cell,()->go("source"));
        btn("设置比赛谱面",x+cell+4,25+step()*5,cell,()->go("round"));
        btn("解绑目标",x+2*(cell+4),25+step()*5,cell,()->go("unbind"));
        btn("开始倒计时",x,25+step()*6,cell,()->go("start"));
        btn("结束本轮",x+cell+4,25+step()*6,cell,()->go("end"));
        btn("轮次历史",x+2*(cell+4),25+step()*6,cell,()->go("history"));
        btn("返回控制台",x,25+step()*7,w,this::close);
    }
    @Override public void render(DrawContext c,int mx,int my,float delta){
        c.fill(0,0,width,height,0xee0c1420);int x=left();
        c.drawText(textRenderer,"DIRECTOR / 场馆导演台",x,10,0xff7de7dd,false);
        String[] labels={"频道","直播选手","比赛谱面","音响增益"};
        for(int i=0;i<labels.length;i++)c.drawText(textRenderer,labels[i],x,29+i*step(),0xffc3d0dc,false);
        super.render(c,mx,my,delta);
    }
    @Override public boolean shouldPause(){return false;}
    @Override public void close(){if(client!=null)client.setScreen(parent);}
}
