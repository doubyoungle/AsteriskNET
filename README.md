# AsteriskNET

[![CI](https://github.com/doubyoungle/AsteriskNET/actions/workflows/ci.yml/badge.svg)](https://github.com/doubyoungle/AsteriskNET/actions/workflows/ci.yml)

A standalone Android app that extracts the **Network status** page shared by
[AsteriskBOX](https://github.com/Asterisk4Magisk/AsteriskBOX) and
[AsteriskMETA](https://github.com/Asterisk4Magisk/AsteriskMETA) and runs it
without either proxy core.

The page keeps the original information architecture: public exit addresses
first, then the local network, then the probe privacy note. The only new
capability is a local address history, because a standalone status app is most
useful when it can tell you that your exit IP changed.

## Features

- **Public addresses** — one card per family (IPv4 / IPv6), each showing the
  general exit address and the Cloudflare exit address, side by side on wide
  screens and stacked on phones.
- **Rich probe details** — country flag and location, Cloudflare data center
  (colo), ASN, ISP, WARP status, request duration, and copy-on-tap for every
  value.
- **Per-family retry and refresh** — a family that fails (timeout, blocked
  request, invalid response, no address allocated) keeps its last results until
  the retry settles; the top bar reflects the overall refresh state.
- **Local network** — local IPv4/IPv6 addresses, default gateway, DNS servers
  and interface name, updated live from `ConnectivityManager` callbacks and
  copied with one tap.
- **Address history** — the app records a new entry whenever a family's exit
  address changes (40 entries), persisted as JSON in the app's private storage
  and clearable from the page.
- **Bilingual UI** — English and Simplified Chinese, Material 3 dynamic color,
  edge-to-edge layout, light and dark themes.

## What changed from the bundled page

| Original page | AsteriskNET |
|---|---|
| Probes can run through the running core's proxy groups | Probes always run on the current network |
| "Measurement target" picker (group list, entry/exit comparison) | Removed; only the "current network" branch remains |
| Results stay in memory | Results stay in memory, plus a private on-disk address history |
| Part of the monitoring section inside a proxy client | A single-purpose app with one screen |

## Probe endpoints

| Family | Purpose | Endpoint |
|---|---|---|
| IPv4 | General exit (GeoJS) | `https://ipv4.geojs.io/v1/ip/geo.json` |
| IPv6 | General exit (GeoJS) | `https://ipv6.geojs.io/v1/ip/geo.json` |
| IPv4 | Cloudflare exit | `https://ipv4.icanhazip.com/cdn-cgi/trace` |
| IPv6 | Cloudflare exit | `https://ipv6.icanhazip.com/cdn-cgi/trace` |

Requests time out after 15 seconds and are limited to 8 KiB of response data.
The parser accepts Cloudflare `cdn-cgi/trace` key/value text, GeoJS-style JSON
and plain-text addresses, and reports "address not allocated" when an endpoint
answers with the other address family.

## Build

Requirements: JDK 26, Android SDK platform `android-37.2`, build-tools
`37.0.0`, and the Android NDK is **not** needed.

```powershell
.\gradlew.bat :app:assembleDebug
```

The debug build uses the application id `org.asterisk.zcc.anet.debug`, so it
installs next to a release build. The APK lands in
`app/build/outputs/apk/debug/`.

CI runs unit tests, lint, and both debug and release assemblies on every push
to `main` and every pull request, and uploads the debug APK as an artifact.

## Privacy

The app has no proxy, no analytics and no background work. It contacts the four
probe endpoints above directly, keeps probe results in memory, and writes only
the address history to its private `filesDir`. Clearing the history from the
page deletes that file.

## License

GPL-3.0. The UI structure, probe models and endpoint set are derived from
AsteriskBOX and AsteriskMETA, which are also GPL-3.0.

---

## 中文说明

AsteriskNET 把 AsteriskBOX / AsteriskMETA 主界面里的「网络状态」页单独提取成一个
应用，不包含任何代理核心：

- 公网地址：IPv4 / IPv6 各一张卡片，分别显示通用出口（GeoJS）和
  Cloudflare 节点出口，含国旗、地区、机房、ASN、ISP、WARP、耗时，点按即可复制；
- 本地网络：本地 IPv4/IPv6、默认网关、DNS、网卡，随网络变化实时更新；
- 地址历史：出口地址变化时自动记录（最多 40 条），只保存在应用私有目录，可一键清除；
- 支持中英文、深浅色与动态取色。

与原页面相比，删除了依赖运行中核心的策略组选择（入口/出口对照），探测始终走当前网络；
新增了地址历史。构建需要 JDK 26 与 Android SDK 37.2，直接运行
`.\gradlew.bat :app:assembleDebug` 即可。
