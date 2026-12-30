# Patches

> Generated from `patches-list.json` — **v1.0.0** (`main`) · **2 patches** across **1 app** · back to [README](README.md)

---

## AccuWeather (com.accuweather.android)

**Supported versions:** `21.2.3-1-rc`

| Patch | Details |
|---|---|
| **Enable Premium+** | Unlocks AccuWeather's Premium+ features locally inside the app. Server-checked weather content still requires a subscription. |
| **Fix Firebase after re-signing** | Lets Firebase, Remote Config, and other Google APIs that check the app's certificate header accept it after Morphe re-signs it, by sending AccuWeather's original certificate fingerprint. |

---
