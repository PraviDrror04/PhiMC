package dev.dsh.phimc.conference;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import java.util.function.Consumer;

/** Each physical tile persists only its channel and canvas coordinates, not video data. */
public final class StageEndpoint extends BlockEntity {
    private static Consumer<StageEndpoint> clientSink = e -> {};
    static void installClientSink(Consumer<StageEndpoint> sink){clientSink=sink;}
    static void visible(StageEndpoint endpoint){clientSink.accept(endpoint);}
    private String channel="";
    private int tileX=0,tileY=0,canvasW=1,canvasH=1;
    private float gain=1;
    public StageEndpoint(BlockPos pos, BlockState state){super(ConferenceMod.ENDPOINT,pos,state);}
    public String channel(){return channel;}
    public int tileX(){return tileX;} public int tileY(){return tileY;}
    public int canvasW(){return canvasW;} public int canvasH(){return canvasH;}
    public float gain(){return gain;}
    public boolean speaker(){return getCachedState().isOf(ConferenceMod.SPEAKER);}
    public Direction facing(){return getCachedState().get(Properties.HORIZONTAL_FACING);}
    public void link(String name,int x,int y,int w,int h){
        if(!StageMath.channel(name))throw new IllegalArgumentException("channel");
        StageMath.uv(x,y,w,h);
        channel=name;tileX=x;tileY=y;canvasW=w;canvasH=h;changed();
    }
    public void setGain(float value){gain=(float)StageMath.clamp(value,0,2);changed();}
    public void unlink(){channel="";tileX=tileY=0;canvasW=canvasH=1;changed();}
    private void changed(){
        markDirty();
        if(world!=null&&!world.isClient())world.updateListeners(pos,getCachedState(),getCachedState(),Block.NOTIFY_LISTENERS);
    }
    @Override protected void writeNbt(NbtCompound nbt,RegistryWrapper.WrapperLookup lookup){
        super.writeNbt(nbt,lookup);
        nbt.putString("channel",channel);nbt.putInt("x",tileX);nbt.putInt("y",tileY);
        nbt.putInt("width",canvasW);nbt.putInt("height",canvasH);nbt.putFloat("gain",gain);
    }
    @Override protected void readNbt(NbtCompound nbt,RegistryWrapper.WrapperLookup lookup){
        super.readNbt(nbt,lookup);
        String c=nbt.getString("channel");channel=StageMath.channel(c)?c:"";
        canvasW=Math.max(1,Math.min(StageMath.MAX_WIDTH,nbt.getInt("width")));
        canvasH=Math.max(1,Math.min(StageMath.MAX_HEIGHT,nbt.getInt("height")));
        tileX=Math.max(0,Math.min(canvasW-1,nbt.getInt("x")));
        tileY=Math.max(0,Math.min(canvasH-1,nbt.getInt("y")));
        gain=nbt.contains("gain")?(float)StageMath.clamp(nbt.getFloat("gain"),0,2):1;
        if(!Float.isFinite(gain))gain=1;
    }
    @Override public NbtCompound toInitialChunkDataNbt(RegistryWrapper.WrapperLookup lookup){return createNbt(lookup);}
    @Override public Packet<ClientPlayPacketListener> toUpdatePacket(){return BlockEntityUpdateS2CPacket.create(this);}
}
