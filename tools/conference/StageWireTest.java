import dev.dsh.phimc.conference.StageWire;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.*;
public class StageWireTest {
    static void check(boolean x,String msg){if(!x)throw new AssertionError(msg);}
    static byte[] jpeg(int w,int h)throws Exception{
        var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB),"jpeg",out);return out.toByteArray();
    }
    public static void main(String[] args)throws Exception{
        byte[] frame=jpeg(480,270);
        check(StageWire.videoSize(frame),"valid frame");
        check(!StageWire.videoSize(jpeg(481,270)),"reject dimensions");
        check(!StageWire.videoSize(new byte[StageWire.MAX_JPEG+1]),"reject excess size");
        check(!StageWire.videoSize(new byte[]{(byte)0xff,(byte)0xd8,0,0}),"reject corrupt marker");
        byte[] p=StageWire.encode(StageWire.VIDEO,out->StageWire.bytes(out,frame));
        try(var in=StageWire.read(p)){check(in.readUnsignedByte()==StageWire.VIDEO,"type");check(java.util.Arrays.equals(frame,StageWire.bytes(in,StageWire.MAX_JPEG)),"frame roundtrip");}
        byte[] malicious=StageWire.encode(StageWire.VIDEO,out->out.writeInt(Integer.MAX_VALUE));
        try(var in=StageWire.read(malicious)){in.readByte();try{StageWire.bytes(in,StageWire.MAX_JPEG);throw new AssertionError("oversize accepted");}catch(IOException expected){}}
        System.out.println("PASS: JPEG bounds, dimensions, malformed data and packet round trip");
    }
}
