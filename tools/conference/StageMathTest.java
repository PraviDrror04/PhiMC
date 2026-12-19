import dev.dsh.phimc.conference.StageMath;
public class StageMathTest {
    private static void check(boolean v,String msg){if(!v)throw new AssertionError(msg);}
    private static double power(StageMath.Stereo s){return s.left()*s.left()+s.right()*s.right();}
    public static void main(String[] a) {
        for(int h=1;h<=StageMath.MAX_HEIGHT;h++)for(int w=1;w<=StageMath.MAX_WIDTH;w++){
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                var u=StageMath.uv(x,y,w,h);check(u.u1()>u.u0()&&u.v1()>u.v0(),"tile area");
                if(x+1<w)check(u.u1()==StageMath.uv(x+1,y,w,h).u0(),"horizontal seamless UV");
                if(y+1<h)check(u.v1()==StageMath.uv(x,y+1,w,h).v0(),"vertical seamless UV");
            }
        }
        check(StageMath.channel("hall-a")&&!StageMath.channel("../bad")&&!StageMath.channel(""),"channel validation");
        var close=StageMath.speaker(2,0,0,1,0,1,1,false);
        var far=StageMath.speaker(20,0,0,1,0,1,1,false);
        check(power(close)>power(far),"distance attenuation");
        check(close.right()>close.left(),"right pan");
        var left=StageMath.speaker(-2,0,0,1,0,1,1,false);
        check(left.left()>left.right(),"left pan");
        check(power(StageMath.speaker(2,0,0,1,0,1,1,true))<power(close),"occlusion");
        check(power(StageMath.speaker(2,0,0,1,0,1,-1,false))<power(close),"rear attenuation");
        check(power(StageMath.speaker(64,0,0,1,0,1,1,false))==0,"range cutoff");
        try{StageMath.uv(4,1,4,2);throw new AssertionError("bad tile accepted");}catch(IllegalArgumentException expected){}
        System.out.println("PASS: all 16×9 canvas size combinations, channel validation, distance, facing, pan, wall and range");
    }
}
