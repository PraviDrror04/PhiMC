package dev.dsh.phimc.conference;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import java.io.*;

/** One bounded custom payload per direction. No Java serialization or unbounded allocation. */
public final class StageWire {
    private StageWire() {}
    public static final int MAX_PACKET = 30_000, MAX_JPEG = 27_000, RATE = 24_000, SAMPLES = 1200;
    public static final int SUBSCRIBE=1, VIDEO=2, AUDIO=3, RESULT=4, STATUS=5, COUNTDOWN=6, START=7, END=8, CLEAR=9;
    public record Up(byte[] data) implements CustomPayload {
        public static final Id<Up> ID = new Id<>(Identifier.of("phimcstage","up"));
        public static final PacketCodec<RegistryByteBuf,Up> CODEC = new PacketCodec<>() {
            public Up decode(RegistryByteBuf b) { return new Up(b.readByteArray(MAX_PACKET)); }
            public void encode(RegistryByteBuf b, Up p) { b.writeByteArray(p.data); }
        };
        public Id<Up> getId() { return ID; }
    }
    public record Down(byte[] data) implements CustomPayload {
        public static final Id<Down> ID = new Id<>(Identifier.of("phimcstage","down"));
        public static final PacketCodec<RegistryByteBuf,Down> CODEC = new PacketCodec<>() {
            public Down decode(RegistryByteBuf b) { return new Down(b.readByteArray(MAX_PACKET)); }
            public void encode(RegistryByteBuf b, Down p) { b.writeByteArray(p.data); }
        };
        public Id<Down> getId() { return ID; }
    }
    @FunctionalInterface public interface Write {void run(DataOutputStream out) throws IOException;}
    public static byte[] encode(int type, Write writer) {
        try {
            var bytes=new ByteArrayOutputStream(); var out=new DataOutputStream(bytes);
            out.writeByte(type);writer.run(out);out.flush();
            if(bytes.size()>MAX_PACKET) throw new IOException("packet length");
            return bytes.toByteArray();
        } catch(IOException e){throw new IllegalArgumentException(e);}
    }
    public static DataInputStream read(byte[] data) throws IOException {
        if(data==null||data.length<1||data.length>MAX_PACKET)throw new IOException("packet length");
        return new DataInputStream(new ByteArrayInputStream(data));
    }
    public static String str(DataInputStream in,int max) throws IOException {
        String s=in.readUTF(); if(s.length()>max)throw new IOException("string length");return s;
    }
    public static byte[] bytes(DataInputStream in,int max) throws IOException {
        int n=in.readInt();if(n<0||n>max||n>in.available())throw new IOException("binary length");
        return in.readNBytes(n);
    }
    public static void bytes(DataOutputStream out,byte[] data)throws IOException {out.writeInt(data.length);out.write(data);}
    /** Read JPEG dimensions without decoding or allocating an attacker-controlled bitmap. */
    public static boolean videoSize(byte[] a) {
        if(a.length<4||a.length>MAX_JPEG||(a[0]&255)!=255||(a[1]&255)!=216)return false;
        int p=2;
        while(p+4<=a.length){
            if((a[p++]&255)!=255)return false;
            int marker=a[p++]&255;
            while(marker==255&&p<a.length)marker=a[p++]&255;
            if(marker==0xda||marker==0xd9)return false;
            if(p+2>a.length)return false;
            int len=((a[p]&255)<<8)|(a[p+1]&255);
            if(len<2||p+len>a.length)return false;
            if(marker==0xc0||marker==0xc1||marker==0xc2){
                if(len<8)return false;
                int h=((a[p+3]&255)<<8)|(a[p+4]&255), w=((a[p+5]&255)<<8)|(a[p+6]&255);
                return w==480&&h==270;
            }
            p+=len;
        } return false;
    }
}
