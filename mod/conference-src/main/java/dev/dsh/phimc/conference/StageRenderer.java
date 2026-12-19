package dev.dsh.phimc.conference;

import net.minecraft.client.render.*;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

/** Render every tile from a single shared texture using continuous, aspect-correct UVs. */
final class StageRenderer implements BlockEntityRenderer<StageEndpoint> {
    StageRenderer(BlockEntityRendererFactory.Context context){}
    @Override public int getRenderDistance(){return 96;}
    @Override public void render(StageEndpoint e,float delta,MatrixStack matrices,VertexConsumerProvider providers,int light,int overlay){
        if(e.speaker()||e.channel().isEmpty())return;
        Identifier texture=ConferenceClient.texture(e.channel());if(texture==null)return;
        Direction front=e.facing(),right=front.rotateYCounterclockwise();
        float cw=e.canvasW(),ch=e.canvasH();
        // Center the 16:9 canvas inside the physical panel rectangle, with black bars.
        float fitW=Math.min(cw,ch*16f/9),fitH=Math.min(ch,cw*9f/16);
        float bx=(cw-fitW)/2,by=(ch-fitH)/2;
        float x0=Math.max(e.tileX(),bx),x1=Math.min(e.tileX()+1,bx+fitW);
        float y0=Math.max(e.tileY(),by),y1=Math.min(e.tileY()+1,by+fitH);
        if(x0>=x1||y0>=y1)return;
        var consumer=providers.getBuffer(RenderLayer.getEntityCutoutNoCull(texture));
        var matrix=matrices.peek();
        vert(consumer,matrix,front,right,x0-e.tileX(),y0-e.tileY(),(x0-bx)/fitW,(y0-by)/fitH);
        vert(consumer,matrix,front,right,x0-e.tileX(),y1-e.tileY(),(x0-bx)/fitW,(y1-by)/fitH);
        vert(consumer,matrix,front,right,x1-e.tileX(),y1-e.tileY(),(x1-bx)/fitW,(y1-by)/fitH);
        vert(consumer,matrix,front,right,x1-e.tileX(),y0-e.tileY(),(x1-bx)/fitW,(y0-by)/fitH);
    }
    private static void vert(VertexConsumer v,MatrixStack.Entry m,Direction normal,Direction right,float x,float y,float u,float texV){
        v.vertex(m.getPositionMatrix(),0.5f+normal.getOffsetX()*0.502f+right.getOffsetX()*(x-0.5f),
                1-y,0.5f+normal.getOffsetZ()*0.502f+right.getOffsetZ()*(x-0.5f))
                .color(255,255,255,255).texture(u,texV).overlay(OverlayTexture.DEFAULT_UV)
                .light(LightmapTextureManager.MAX_LIGHT_COORDINATE).normal(m,normal.getOffsetX(),0,normal.getOffsetZ());
    }
}
