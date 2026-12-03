package jp.seiyo.estate;

import com.google.gson.*;
import jp.seiyo.estate.core.LandModel;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** 起動時に seiyo_map から取得する。失敗した時は前回のキャッシュを使う。 */
public final class EstateData {
    public record Snapshot(LandModel land, Map<String, Long> prices, double landScale, boolean cached) {}

    private static final String[] FILES = {"rail.json", "train.json", "station.csv", "block-prices.json"};
    private static volatile CompletableFuture<Snapshot> current;

    public static CompletableFuture<Snapshot> get() { return current; }

    public static synchronized CompletableFuture<Snapshot> reload() {
        current = CompletableFuture.supplyAsync(EstateData::load);
        current.whenComplete((s, e) -> {
            if (e != null) EstateMod.LOG.error("査定データを読み込めませんでした", e);
            else EstateMod.LOG.info("査定データ: 駅 {} / 価格 {} 件{}", s.land().stationCount(), s.prices().size(), s.cached() ? "(キャッシュ)" : "");
        });
        return current;
    }

    private static Snapshot load() {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("seiyo_estate");
        Path cache = dir.resolve("cache");
        try {
            Files.createDirectories(cache);
            JsonObject config = config(dir.resolve("config.json"));
            String base = config.get("baseUrl").getAsString();
            double scale = config.get("landScale").getAsDouble();
            try {
                HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NORMAL).build();
                Map<String, String> fresh = new HashMap<>();
                for (String name : FILES) {
                    HttpRequest req = HttpRequest.newBuilder(URI.create(base + name)).timeout(Duration.ofSeconds(30)).build();
                    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                    if (res.statusCode() != 200) throw new IOException(name + ": HTTP " + res.statusCode());
                    fresh.put(name, res.body());
                }
                Snapshot snapshot = parse(fresh, scale, false); // 読めることを確かめてから保存
                for (var e : fresh.entrySet()) Files.writeString(cache.resolve(e.getKey()), e.getValue());
                return snapshot;
            } catch (Exception e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                EstateMod.LOG.warn("取得に失敗したためキャッシュを使います: {}", e.toString());
                Map<String, String> old = new HashMap<>();
                for (String name : FILES) old.put(name, Files.readString(cache.resolve(name)));
                return parse(old, scale, true);
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static JsonObject config(Path file) throws IOException {
        if (!Files.exists(file)) {
            Files.writeString(file, "{\n  \"baseUrl\": \"https://raw.githubusercontent.com/seiyo-project/seiyo_map/main/\",\n  \"landScale\": 1.0\n}\n");
        }
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    private static Snapshot parse(Map<String, String> files, double scale, boolean cached) {
        Map<String, Long> prices = new HashMap<>();
        for (var e : JsonParser.parseString(files.get("block-prices.json")).getAsJsonObject().entrySet()) {
            prices.put(e.getKey(), e.getValue().getAsLong());
        }
        LandModel land = LandModel.load(files.get("rail.json"), files.get("train.json"), files.get("station.csv"));
        return new Snapshot(land, prices, scale, cached);
    }
}
