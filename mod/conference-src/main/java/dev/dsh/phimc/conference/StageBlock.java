package dev.dsh.phimc.conference;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.*;
import net.minecraft.block.entity.*;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

public final class StageBlock extends BlockWithEntity {
    public static final MapCodec<StageBlock> CODEC = createCodec(StageBlock::new);
    public StageBlock(Settings settings) {
        super(settings);
        setDefaultState(getStateManager().getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.NORTH));
    }
    @Override protected MapCodec<StageBlock> getCodec() { return CODEC; }
    @Override protected void appendProperties(StateManager.Builder<Block,BlockState> builder){
        builder.add(Properties.HORIZONTAL_FACING);
    }
    @Override public BlockState getPlacementState(ItemPlacementContext ctx){
        return getDefaultState().with(Properties.HORIZONTAL_FACING,ctx.getHorizontalPlayerFacing().getOpposite());
    }
    @Override public BlockRenderType getRenderType(BlockState state){return BlockRenderType.MODEL;}
    @Nullable @Override public BlockEntity createBlockEntity(BlockPos pos,BlockState state){return new StageEndpoint(pos,state);}
    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(World world,BlockState state,BlockEntityType<T> type){
        if(!world.isClient())return null;
        return validateTicker(type,ConferenceMod.ENDPOINT,(w,p,s,e)->StageEndpoint.visible(e));
    }
}
