package dev.dsh.phimc.conference;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.state.property.Properties;

/** Registered only by conferenceGameTestJar; not shipped in the production conference jar. */
public final class StageGameTest {
    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE)
    public void assembleAndPersist(TestContext c){
        for(int x=1;x<=3;x++)for(int y=1;y<=2;y++)
            c.setBlockState(new BlockPos(x,y,2),ConferenceMod.SCREEN.getDefaultState().with(Properties.HORIZONTAL_FACING,Direction.NORTH));
        StageEndpoint tile=c.getBlockEntity(new BlockPos(2,1,2));
        StageCommands.bindEndpoint(c.getWorld(),tile,"testhall");
        for(int x=1;x<=3;x++)for(int y=1;y<=2;y++){
            StageEndpoint e=c.getBlockEntity(new BlockPos(x,y,2));
            c.assertTrue(e.channel().equals("testhall")&&e.canvasW()==3&&e.canvasH()==2,"all panels linked");
            c.assertTrue(e.tileX()==3-x&&e.tileY()==2-y,"correct viewing orientation");
        }
        var saved=tile.createNbt(c.getWorld().getRegistryManager());
        var restored=new StageEndpoint(tile.getPos(),tile.getCachedState());
        restored.readNbt(saved,c.getWorld().getRegistryManager());
        c.assertTrue(restored.channel().equals("testhall")&&restored.canvasW()==3&&restored.tileX()==tile.tileX(),"tile NBT persists");
        c.setBlockState(new BlockPos(1,1,3),ConferenceMod.SPEAKER);
        StageEndpoint speaker=c.getBlockEntity(new BlockPos(1,1,3));
        StageCommands.bindEndpoint(c.getWorld(),speaker,"testhall");speaker.setGain(1.5f);
        c.assertTrue(speaker.speaker()&&speaker.channel().equals("testhall")&&speaker.gain()==1.5f,"speaker binding");
        c.complete();
    }
    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE)
    public void rejectNonRectangular(TestContext c){
        c.setBlockState(new BlockPos(1,1,2),ConferenceMod.SCREEN);
        c.setBlockState(new BlockPos(1,2,2),ConferenceMod.SCREEN);
        c.setBlockState(new BlockPos(2,1,2),ConferenceMod.SCREEN);
        StageEndpoint e=c.getBlockEntity(new BlockPos(1,1,2));
        boolean rejected=false;
        try{StageCommands.bindEndpoint(c.getWorld(),e,"testhall");}catch(IllegalArgumentException expected){rejected=true;}
        c.assertTrue(rejected&&e.channel().isEmpty(),"L-shape must not partially bind");
        c.complete();
    }
    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE)
    public void independentStages(TestContext c){
        var hub=StageServer.of(c.getWorld().getServer());
        var a=hub.create("test_a");var b=hub.create("test_b");
        hub.setupRound(a,"chart-a");hub.setupRound(b,"chart-b");
        c.assertTrue(a!=b&&a.chart.equals("chart-a")&&b.chart.equals("chart-b"),"independent round state");
        boolean rejected=false;try{hub.start(a);}catch(IllegalArgumentException expected){rejected=true;}
        c.assertTrue(rejected&&a.phase==StageServer.IDLE,"no start without online participants");
        c.complete();
    }
}
