package dev.dsh.phimc.conference;

import dev.dsh.phimc.PhiMCRegistry;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.*;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.*;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

public final class ConferenceMod implements ModInitializer {
    public static StageBlock SCREEN, SPEAKER;
    public static BlockEntityType<StageEndpoint> ENDPOINT;
    public static Identifier id(String path){return Identifier.of("phimcstage",path);}
    @Override public void onInitialize(){
        // Hit sounds must also be registered on the dedicated server; the client call is idempotent.
        PhiMCRegistry.registerHitSounds();
        SCREEN=Registry.register(Registries.BLOCK,id("screen"),new StageBlock(AbstractBlock.Settings.create().strength(1.4f).luminance(s->3)));
        SPEAKER=Registry.register(Registries.BLOCK,id("speaker"),new StageBlock(AbstractBlock.Settings.create().strength(1.8f)));
        BlockItem screen=Registry.register(Registries.ITEM,id("screen"),new BlockItem(SCREEN,new Item.Settings()));
        BlockItem speaker=Registry.register(Registries.ITEM,id("speaker"),new BlockItem(SPEAKER,new Item.Settings()));
        ENDPOINT=Registry.register(Registries.BLOCK_ENTITY_TYPE,id("endpoint"),
                BlockEntityType.Builder.create(StageEndpoint::new,SCREEN,SPEAKER).build(null));
        Registry.register(Registries.ITEM_GROUP,id("conference"),FabricItemGroup.builder()
                .displayName(Text.translatable("itemGroup.phimcstage.conference"))
                .icon(()->new ItemStack(screen)).entries((ctx,entries)->{entries.add(screen);entries.add(speaker);}).build());
        PayloadTypeRegistry.playC2S().register(StageWire.Up.ID,StageWire.Up.CODEC);
        PayloadTypeRegistry.playS2C().register(StageWire.Down.ID,StageWire.Down.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(StageWire.Up.ID,(packet,context)->
                // API executes play payloads on the server thread.
                StageServer.of(context.server()).receive(context.player(),packet.data()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->StageServer.of(server).disconnect(handler.player));
        ServerLifecycleEvents.SERVER_STOPPED.register(StageServer::remove);
        ServerTickEvents.END_SERVER_TICK.register(server->StageServer.of(server).tick());
        CommandRegistrationCallback.EVENT.register((dispatcher,registryAccess,environment)->StageCommands.register(dispatcher));
    }
}
