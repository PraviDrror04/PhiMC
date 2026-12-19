import dev.dsh.phimc.core.audio.WavSource;
import javax.sound.sampled.AudioFormat;
public class ConferenceAudioTest {
    static void check(boolean yes,String m){if(!yes)throw new AssertionError(m);}
    static void set(Object o,String name,Object v)throws Exception{var f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,v);}
    static void put(byte[] data,int i,int v){data[i]=(byte)v;data[i+1]=(byte)(v>>8);}
    static short get(byte[] data,int i){return (short)((data[i]&255)|(data[i+1]<<8));}
    public static void main(String[] a)throws Exception {
        WavSource src=new WavSource();
        check(src.conferencePcm(0,10,24000).length==0,"no audio");
        byte[] stereo=new byte[16];
        for(int frame=0;frame<4;frame++){put(stereo,frame*4,frame*1000);put(stereo,frame*4+2,frame*3000);}
        set(src,"pcm",stereo);
        set(src,"format",new AudioFormat(48000,16,2,true,false));
        var block=src.conferencePcm(0,4,24000);
        check(block.length==8,"size");check(get(block,0)==0&&get(block,2)==4000,"48k downsample and stereo mono");
        check(get(block,4)==0&&get(block,6)==0,"tail silence");
        check(src.conferencePcm(-1,1,24000).length==0,"negative bounds");
        check(src.conferencePcm(0,4801,24000).length==0,"bounded allocation");
        System.out.println("PASS: 48 kHz stereo PCM tap → 24 kHz mono, silence and bounds");
    }
}
