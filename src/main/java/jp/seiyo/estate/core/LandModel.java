package jp.seiyo.estate.core;

import com.google.gson.*;
import java.text.Normalizer;
import java.util.*;

/** 添付HTMLの地価エンジンの移植。Minecraft に依存しない。単位は万CP/チャンク。 */
public final class LandModel {
    static final double MIN = 0.1, MAX = 5000.0 / 30, SNAP_RADIUS = 100, SPLIT_TOL = 16;

    record Pos(String name, double x, double z) {}
    record Price(double x, double z, double front, double radius) {}
    record Row(double users, int grade, List<String> attrs) {}
    private record Sec(String from, String to, double w, List<double[]> pts) {}

    private final List<Price> prices;

    private LandModel(List<Price> prices) { this.prices = prices; }

    public int stationCount() { return prices.size(); }

    public double priceAt(double x, double z) {
        double sum = 0;
        for (Price p : prices) {
            double d = Math.hypot(p.x - x, p.z - z);
            if (d < p.radius) sum += Math.pow(p.front * falloff(d, p.radius), 3);
        }
        return Math.max(MIN, Math.min(MAX, Math.round(Math.cbrt(sum) * 10) / 10.0));
    }

    static double falloff(double d, double r) {
        if (d >= r) return 0;
        double core = Math.exp(-d / (r / 6)), wide = Math.exp(-d / (r / 2)), edge = 1 - Math.pow(d / r, 2);
        return (0.55 * core + 0.45 * wide) * edge;
    }

    static double cap(double u) {
        if (u <= 0) return MIN;
        double[][] s = {{100, 60 / 30.0}, {1000, 250 / 30.0}, {10000, 600 / 30.0}, {100000, 1500 / 30.0}, {1000000, 3500 / 30.0}, {3000000, 5000 / 30.0}};
        if (u <= s[0][0]) return Math.max(MIN, Math.round(s[0][1] * u / s[0][0]));
        if (u >= s[s.length - 1][0]) return s[s.length - 1][1];
        for (int i = 1; i < s.length; i++) {
            if (u <= s[i][0]) {
                return Math.round(s[i - 1][1] * Math.pow(u / s[i - 1][0], Math.log(s[i][1] / s[i - 1][1]) / Math.log(s[i][0] / s[i - 1][0])));
            }
        }
        return MAX;
    }

    static double radius(double u) {
        if (u <= 10000) return Math.max(50, Math.round(100 * Math.sqrt(u / 10000)));
        if (u <= 100000) return Math.round(100 * Math.pow(u / 10000, Math.log10(5)));
        if (u <= 1000000) return Math.round(500 * Math.pow(u / 100000, Math.log10(4)));
        return Math.min(3000, Math.round(2000 * Math.pow(u / 1000000, 0.45)));
    }

    static double attributeFactor(List<String> attrs) {
        Map<String, Double> w = Map.ofEntries(Map.entry("商業", 1.2), Map.entry("オフィス", 1.2), Map.entry("娯楽", 1.1),
            Map.entry("レジャー", 1.08), Map.entry("観光", 1.1), Map.entry("住宅", 1.04), Map.entry("行政", 1.08),
            Map.entry("学校", 1.02), Map.entry("工業", 0.9), Map.entry("港湾", 0.92), Map.entry("何もない", 0.8));
        double f = 1;
        for (String a : attrs) f *= w.getOrDefault(a, 1.0);
        return Math.max(0.8, Math.min(1.4, f));
    }

    /** rail.json・train.json・station.csv の中身から組み立てる。 */
    public static LandModel load(String railJson, String trainJson, String stationCsv) {
        Map<String, Pos> stations = new LinkedHashMap<>();
        List<Sec> sections = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonElement el : JsonParser.parseString(railJson).getAsJsonObject().getAsJsonArray("sections")) {
            JsonObject s = el.getAsJsonObject();
            if (!s.has("points") || s.getAsJsonArray("points").size() < 2) continue;
            String from = s.get("from").getAsString(), to = s.get("to").getAsString();
            String a = bare(from), b = bare(to);
            // HTML版と同じ暫定の除外区間
            if ((a.equals("長海") && b.equals("アクアマリンドーム")) || (b.equals("長海") && a.equals("アクアマリンドーム"))) continue;
            List<double[]> pts = new ArrayList<>();
            for (JsonElement p : s.getAsJsonArray("points")) {
                JsonArray v = p.getAsJsonArray();
                pts.add(new double[]{v.get(0).getAsDouble(), v.get(2).getAsDouble()});
            }
            double[] first = pts.get(0), last = pts.get(pts.size() - 1);
            double len = 0;
            for (int i = 1; i < pts.size(); i++) len += dist(pts.get(i - 1), pts.get(i));
            double straight = dist(first, last);
            String fid = s.get("fromStationId").getAsString(), tid = s.get("toStationId").getAsString();
            stations.putIfAbsent(fid, new Pos(from, first[0], first[1]));
            stations.putIfAbsent(tid, new Pos(to, last[0], last[1]));
            if (!seen.add(pair(fid, tid))) continue;
            if (straight > 0 && len > straight * 3) pts = List.of(first, last);
            double w = s.has("distanceM") ? s.get("distanceM").getAsDouble() : 0;
            sections.add(new Sec(fid, tid, w, pts));
        }
        JsonObject train = JsonParser.parseString(trainJson).getAsJsonArray().get(0).getAsJsonObject();
        addRouteStations(stations, sections, train);
        return price(stations, stationCsv);
    }

    /** 系統データにしか無い駅を、HTML版と同じ条件で追加する。 */
    private static void addRouteStations(Map<String, Pos> stations, List<Sec> sections, JsonObject train) {
        Map<String, Pos> extra = new LinkedHashMap<>();
        if (train.has("stations")) {
            for (var e : train.getAsJsonObject("stations").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                if (o.has("x") && o.has("z")) {
                    extra.put(e.getKey(), new Pos(o.has("name") ? o.get("name").getAsString() : "", o.get("x").getAsDouble(), o.get("z").getAsDouble()));
                }
            }
        }
        // 通過線の途中にある駅で区間を分ける
        Map<Integer, List<Map.Entry<String, Double>>> splits = new LinkedHashMap<>();
        for (var e : extra.entrySet()) {
            if (stations.containsKey(e.getKey())) continue;
            double x = e.getValue().x, z = e.getValue().z, best = Double.MAX_VALUE, along = 0, total = 0;
            int bestSec = -1;
            for (int i = 0; i < sections.size(); i++) {
                List<double[]> p = sections.get(i).pts;
                double c = 0, hit = -1;
                for (int k = 1; k < p.size(); k++) {
                    double[] a = p.get(k - 1), b = p.get(k);
                    double dx = b[0] - a[0], dz = b[1] - a[1], l2 = dx * dx + dz * dz;
                    double t = l2 > 0 ? Math.max(0, Math.min(1, ((x - a[0]) * dx + (z - a[1]) * dz) / l2)) : 0;
                    double d = Math.hypot(x - a[0] - t * dx, z - a[1] - t * dz);
                    if (d < best) { best = d; bestSec = i; hit = c + t * Math.sqrt(l2); }
                    c += Math.sqrt(l2);
                }
                if (bestSec == i && hit >= 0) { along = hit; total = c; }
            }
            if (best > SPLIT_TOL || along < 1 || along > total - 1) continue;
            splits.computeIfAbsent(bestSec, k -> new ArrayList<>()).add(Map.entry(e.getKey(), along));
        }
        List<Sec> removed = new ArrayList<>(), added = new ArrayList<>();
        for (var e : splits.entrySet()) {
            Sec sec = sections.get(e.getKey());
            List<Map.Entry<String, Double>> list = e.getValue();
            list.sort(Map.Entry.comparingByValue());
            double total = 0;
            for (int i = 1; i < sec.pts.size(); i++) total += dist(sec.pts.get(i - 1), sec.pts.get(i));
            String prev = sec.from;
            double at = 0;
            for (int i = 0; i <= list.size(); i++) {
                String id = i < list.size() ? list.get(i).getKey() : sec.to;
                double next = i < list.size() ? list.get(i).getValue() : total;
                if (i < list.size()) stations.putIfAbsent(id, extra.get(id));
                // 地価の駅判定には接続と距離だけを使うので、分割後の線形は持たない
                added.add(new Sec(prev, id, Math.round(sec.w * (next - at) / total * 10) / 10.0, List.of()));
                prev = id;
                at = next;
            }
            removed.add(sec);
        }
        sections.removeIf(s -> removed.stream().anyMatch(r -> r == s));
        sections.addAll(added);

        // 近い駅の同一視(停車系統の多い駅へ寄せる)
        List<List<String>> routes = new ArrayList<>();
        Map<String, Integer> stops = new LinkedHashMap<>();
        for (JsonElement r : train.getAsJsonArray("routes")) {
            List<String> ids = new ArrayList<>();
            if (r.getAsJsonObject().has("stations")) {
                for (JsonElement s : r.getAsJsonObject().getAsJsonArray("stations")) ids.add(s.getAsString().split("_")[0]);
            }
            routes.add(ids);
            for (String id : new LinkedHashSet<>(ids)) stops.merge(id, 1, Integer::sum);
        }
        List<String> geo = new ArrayList<>(stations.keySet());
        Set<String> all = new LinkedHashSet<>(geo);
        all.addAll(stops.keySet());
        Map<String, String> alias = new HashMap<>();
        for (String id : all) {
            Pos p = stations.getOrDefault(id, extra.get(id));
            if (p == null) continue;
            int own = stops.getOrDefault(id, 0);
            String best = null;
            double score = Double.MAX_VALUE;
            for (String gid : geo) {
                int g = stops.getOrDefault(gid, 0);
                if (gid.equals(id) || (stations.containsKey(id) && g <= own)) continue;
                Pos q = stations.get(gid);
                double d = Math.hypot(p.x - q.x, p.z - q.z);
                if (d <= SNAP_RADIUS && d / Math.max(1, g) < score) { score = d / Math.max(1, g); best = gid; }
            }
            if (best != null) alias.put(id, best);
        }

        // つながっていない駅の組を直線で補う(その両端の駅が追加される)
        Map<String, Set<String>> adj = new HashMap<>();
        for (Sec s : sections) link(adj, canon(alias, s.from), canon(alias, s.to));
        for (List<String> ids : routes) {
            for (int i = 1; i < ids.size(); i++) {
                String a = canon(alias, ids.get(i - 1)), b = canon(alias, ids.get(i));
                if (a.equals(b) || connected(adj, a, b)) continue;
                if (!stations.containsKey(a) && extra.containsKey(a)) stations.put(a, extra.get(a));
                if (!stations.containsKey(b) && extra.containsKey(b)) stations.put(b, extra.get(b));
                if (stations.containsKey(a) && stations.containsKey(b)) link(adj, a, b);
            }
        }
    }

    private static LandModel price(Map<String, Pos> stations, String csv) {
        Map<String, Row> byName = new HashMap<>(), byCode = new HashMap<>();
        List<List<String>> table = Csv.parse(csv);
        List<String> head = table.get(0).stream().map(String::trim).toList();
        for (List<String> cells : table.subList(1, table.size())) {
            Map<String, String> r = new HashMap<>();
            for (int i = 0; i < head.size(); i++) r.put(head.get(i), i < cells.size() ? cells.get(i).trim() : "");
            String name = r.getOrDefault("駅名", "");
            if (name.isEmpty() || name.startsWith("#")) continue;
            double grade = number(r.get("等級"));
            Row row = new Row(number(r.get("利用者数")), (int) Math.max(1, Math.min(9, grade == 0 ? 5 : grade)),
                Arrays.stream(r.getOrDefault("属性", "").split("[、,，]")).map(String::trim).filter(v -> !v.isEmpty()).toList());
            for (String c : codes(r.getOrDefault("駅番号", ""))) byCode.put(c, row);
            byName.putIfAbsent(key(name), row);
        }
        double[] factor = {1.12, 1.08, 1.04, 1.0, 0.96, 0.92, 0.88, 0.84, 0.8};
        double[] estimate = {1500000, 600000, 250000, 120000, 50000, 15000, 5000, 1500, 500};
        List<Price> out = new ArrayList<>();
        for (Pos st : stations.values()) {
            Row row = byName.get(key(bare(st.name)));
            if (row == null) row = codes(st.name).stream().map(byCode::get).filter(Objects::nonNull).findFirst().orElse(null);
            if (row == null) continue;
            double users = row.users > 0 ? row.users : estimate[row.grade - 1];
            double front = Math.min(MAX, cap(users) * factor[row.grade - 1] * attributeFactor(row.attrs));
            out.add(new Price(st.x, st.z, front, radius(users)));
        }
        return new LandModel(out);
    }

    private static double number(String s) {
        try { return Double.parseDouble(s); } catch (RuntimeException e) { return 0; }
    }
    private static List<String> codes(String s) {
        var m = java.util.regex.Pattern.compile("\\[([^\\]]+)\\]").matcher(s);
        List<String> out = new ArrayList<>();
        while (m.find()) out.add(m.group(1));
        return out;
    }
    private static String bare(String s) { return s.replaceAll("\\[[^\\]]*\\]", "").split("\\|", 2)[0].trim(); }
    private static String key(String s) { return Normalizer.normalize(s, Normalizer.Form.NFKC).replaceAll("\\s+", ""); }
    private static double dist(double[] a, double[] b) { return Math.hypot(a[0] - b[0], a[1] - b[1]); }
    private static String pair(String a, String b) { return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a; }
    private static String canon(Map<String, String> alias, String id) {
        for (int i = 0; i < 20 && alias.containsKey(id); i++) id = alias.get(id);
        return id;
    }
    private static void link(Map<String, Set<String>> adj, String a, String b) {
        if (a.equals(b)) return;
        adj.computeIfAbsent(a, k -> new HashSet<>()).add(b);
        adj.computeIfAbsent(b, k -> new HashSet<>()).add(a);
    }
    private static boolean connected(Map<String, Set<String>> adj, String a, String b) {
        Deque<String> q = new ArrayDeque<>(List.of(a));
        Set<String> seen = new HashSet<>(q);
        while (!q.isEmpty()) {
            for (String n : adj.getOrDefault(q.poll(), Set.of())) {
                if (n.equals(b)) return true;
                if (seen.add(n)) q.add(n);
            }
        }
        return false;
    }
}
