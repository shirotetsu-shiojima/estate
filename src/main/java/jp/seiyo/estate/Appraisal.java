package jp.seiyo.estate;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.registry.Registry;
import net.minecraft.world.World;

import java.util.*;

public final class Appraisal {
    private static final long MAX_VOLUME = 2_000_000;

    public static void run(ServerPlayerEntity player, ServerWorld world, BlockPos a, BlockPos b) {
        var future = EstateData.get();
        if (future == null || !future.isDone()) { say(player, "査定データを読み込み中です。少し待ってください。", Formatting.YELLOW); return; }
        if (future.isCompletedExceptionally()) { say(player, "査定データがありません。/estate reload を試してください。", Formatting.RED); return; }
        EstateData.Snapshot data = future.join();

        int x0 = Math.min(a.getX(), b.getX()), x1 = Math.max(a.getX(), b.getX());
        int y0 = Math.min(a.getY(), b.getY()), y1 = Math.max(a.getY(), b.getY());
        int z0 = Math.min(a.getZ(), b.getZ()), z1 = Math.max(a.getZ(), b.getZ());
        long width = (long) x1 - x0 + 1, height = (long) y1 - y0 + 1, length = (long) z1 - z0 + 1;
        if (width > MAX_VOLUME || length > MAX_VOLUME || width * length > MAX_VOLUME || width * length * height > MAX_VOLUME) {
            say(player, "範囲が大きすぎます(上限 200万ブロック)。", Formatting.RED);
            return;
        }
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                if (!world.isChunkLoaded(cx, cz)) { say(player, "未読み込みのチャンクがあります。近づいてから査定してください。", Formatting.RED); return; }
            }
        }

        long building = 0, priced = 0, unpriced = 0;
        Map<String, Long> missing = new HashMap<>();
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) {
            var state = world.getBlockState(pos.set(x, y, z));
            if (state.isAir()) continue;
            String id = Registry.BLOCK.getId(state.getBlock()).toString();
            Long unit = data.prices().get(id);
            if (unit == null) { unpriced++; missing.merge(id, 1L, Long::sum); }
            else { building += unit; priced++; }
        }

        boolean overworld = world.getRegistryKey() == World.OVERWORLD;
        long area = width * length;
        // HTML版は1点の座標の地価を使う。ここでは選択範囲の中心
        double perChunk = overworld ? data.land().priceAt((x0 + x1 + 1) / 2.0, (z0 + z1 + 1) / 2.0) * data.landScale() : 0;
        long land = Math.round(perChunk * 10000 * area / 256);

        say(player, "―― 不動産査定 " + width + "×" + height + "×" + length + " ――", Formatting.GOLD);
        say(player, "推定物件価値: " + cp(building + land), Formatting.GREEN);
        say(player, "建物価値: " + cp(building) + String.format("(%,d ブロック)", priced), Formatting.WHITE);
        say(player, overworld
            ? String.format("土地価値: %s(%,d m² / %,.1f万CP/チャンク)", cp(land), area, perChunk)
            : "土地価値: 地価データなし(オーバーワールドのみ)", Formatting.WHITE);
        if (unpriced > 0) {
            String top = missing.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(5)
                .map(e -> e.getKey() + "×" + e.getValue()).reduce((p, q) -> p + ", " + q).orElse("");
            say(player, String.format("価格未登録 %,d ブロック: %s", unpriced, top), Formatting.GRAY);
        }
        if (data.cached()) say(player, "※最新データを取得できず、前回のキャッシュで査定しています。", Formatting.YELLOW);
    }

    private static String cp(long v) { return String.format("%,d CP", v); }

    static void say(ServerPlayerEntity player, String message, Formatting color) {
        player.sendMessage(Text.literal(message).formatted(color), false);
    }
}
