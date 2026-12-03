# Seiyo Estate (Minecraft 1.19.2 / Fabric, 要 Fabric API)

## ビルド
- GitHub: このフォルダの中身をリポジトリの直下に push → Actions の成果物 `seiyo-estate` に jar
- 手元: JDK 17以上と Gradle 8.8 で `gradle build` → `build/libs/`

## 使い方
- `/give @s seiyo_estate:wand`
- 左クリックで地点1、右クリックで地点2 → 査定結果がチャットに出る
- `/estate` 再査定 / `/estate clear` 選択解除 / `/estate reload` データ再取得(OP)
- マルチではサーバーとクライアントの両方に入れる

## 設定 `config/seiyo_estate/config.json`
- `baseUrl`: データの取得元
- `landScale`: 地価の倍率。1.0 = 添付HTMLと同じ。現行 seiyo_map の尺度に合わせるなら 30
  (単純な倍率なので、丸めと下限の分だけわずかに差が出る)

## 査定方法
建物 = ブロック単価の合計(空気以外)。土地 = 選択範囲の中心の地価 × X×Z 面積 / 256。
選択範囲内の地面も建物価値に含まれる。
