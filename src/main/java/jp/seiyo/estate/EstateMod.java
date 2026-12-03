package jp.seiyo.estate;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.registry.Registry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static net.minecraft.server.command.CommandManager.literal;

public final class EstateMod implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("seiyo_estate");
    public static final Item WAND = new Item(new Item.Settings().maxCount(1).group(ItemGroup.TOOLS));

    @Override
    public void onInitialize() {
        Registry.register(Registry.ITEM, new Identifier("seiyo_estate", "wand"), WAND);
        EstateData.reload();

        AttackBlockCallback.EVENT.register((player, world, hand, pos, side) -> {
            if (player.isSpectator() || !player.getStackInHand(hand).isOf(WAND)) return ActionResult.PASS;
            if (!world.isClient) Selection.set((ServerPlayerEntity) player, (ServerWorld) world, pos, 0);
            return ActionResult.SUCCESS; // ブロックは壊さない
        });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (player.isSpectator() || hand != Hand.MAIN_HAND || !player.getStackInHand(hand).isOf(WAND)) return ActionResult.PASS;
            if (!world.isClient) Selection.set((ServerPlayerEntity) player, (ServerWorld) world, hit.getBlockPos(), 1);
            return ActionResult.SUCCESS;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(literal("estate")
            .executes(c -> { Selection.appraise(c.getSource().getPlayerOrThrow()); return 1; })
            .then(literal("clear").executes(c -> {
                Selection.clear(c.getSource().getPlayerOrThrow().getUuid());
                c.getSource().sendFeedback(Text.literal("選択を解除しました。"), false);
                return 1;
            }))
            .then(literal("reload").requires(s -> s.hasPermissionLevel(2)).executes(c -> reload(c.getSource())))));

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> Selection.clear(handler.player.getUuid()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> Selection.clearAll());
    }

    private static int reload(ServerCommandSource source) {
        source.sendFeedback(Text.literal("査定データを再取得しています…"), false);
        EstateData.reload().whenComplete((s, e) -> source.getServer().execute(() -> source.sendFeedback(Text.literal(
            e != null ? "取得に失敗しました。ログを確認してください。" : s.cached() ? "取得に失敗したためキャッシュを使います。" : "最新データを読み込みました。"), false)));
        return 1;
    }
}
