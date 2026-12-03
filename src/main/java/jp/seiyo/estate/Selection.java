package jp.seiyo.estate;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

import java.util.*;

/** プレイヤーごとの2点。 */
public final class Selection {
    private record Point(ServerWorld world, BlockPos pos) {}
    private static final Map<UUID, Point[]> POINTS = new HashMap<>();

    public static void set(ServerPlayerEntity player, ServerWorld world, BlockPos pos, int index) {
        Point[] p = POINTS.computeIfAbsent(player.getUuid(), k -> new Point[2]);
        Point next = new Point(world, pos.toImmutable());
        if (next.equals(p[index])) return; // 左クリック長押しの連続発火を無視
        p[index] = next;
        Appraisal.say(player, "地点" + (index + 1) + ": " + pos.toShortString(), Formatting.AQUA);
        if (p[0] != null && p[1] != null && p[0].world() == p[1].world()) {
            Appraisal.run(player, world, p[0].pos(), p[1].pos());
        }
    }

    public static void appraise(ServerPlayerEntity player) {
        Point[] p = POINTS.get(player.getUuid());
        if (p == null || p[0] == null || p[1] == null || p[0].world() != p[1].world()) {
            Appraisal.say(player, "同じディメンションで2点を選択してください。", Formatting.YELLOW);
        } else Appraisal.run(player, p[0].world(), p[0].pos(), p[1].pos());
    }

    public static void clear(UUID id) { POINTS.remove(id); }
    public static void clearAll() { POINTS.clear(); }
}
