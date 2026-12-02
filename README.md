# DBC14 Controller – Phone ko Don Bradman Cricket 14 ka controller banao

Android phone ko USB cable se PC se jodkar **Don Bradman Cricket 14** khelne ke liye gamepad.
PC app ek **virtual Xbox 360 controller** banata hai, isliye game ise real controller ki tarah pehchanta hai
(game ke andar sabhi Xbox control prompts waise hi kaam karenge).

## Downloads

| Kiske liye | File |
|---|---|
| 📱 Mobile (Android) | [`release/DBC14-Controller.apk`](release/DBC14-Controller.apk) |
| 💻 PC (Windows) | **Releases** section se `DBC14-Controller-PC.zip` (GitHub Actions khud build karta hai) |

## Setup (ek baar)

**PC par**
1. `DBC14-Controller-PC.zip` extract karo.
2. `ViGEmBusSetup_x64.msi` install karo (virtual controller driver), phir PC restart karo.
3. `DBC14-Controller-PC.exe` chalao. Firewall puche to *Allow access*.

**Phone par**
1. `DBC14-Controller.apk` install karo (Unknown sources / "Install unknown apps" allow karna padega).
2. **USB debugging ON**: Settings → About phone → *Build number* pe 7 baar tap → Developer options → USB debugging.

## Khelna (USB cable)
1. Phone ko USB cable se PC se jodo, phone pe *Allow USB debugging* popup → **Allow**.
2. PC app khud `adb reverse` chala deta hai (log me "Phone detected on USB" dikhega).
3. Phone app me **Connect** dabao (IP `127.0.0.1`, port `7714`).
4. Dono taraf **CONNECTED** dikhega → DBC14 start karo.

### Bina USB debugging ke (USB tethering)
Phone me *Settings → Hotspot & tethering → USB tethering* ON karo. PC app jo IP dikhata hai
(aksar `192.168.42.x`), use phone app ke **Settings** me daal ke Connect dabao. Same Wi-Fi pe bhi isi tarah chalega.

## Controller layout
```
 [LT] [LB]      BACK   START      [RB] [RT]
                 L3      R3                 (Y)
   ( LEFT )                              (X)   (B)
   ( STICK)      D-PAD   (RIGHT STICK)       (A)
```
### Apna layout banao (customization)
Phone app me upar **Layout** dabao:
- Kisi bhi button / joystick / D-pad ko **tap karke kheencho** → nayi jagah.
- **Do ungli se pinch** ya **−/+ Size** → chhota/bada.
- **Hide** → jo button nahi chahiye use chhupao (edit mode me dobara **Show** kar sakte ho).
- **Label** → button pe apna naam likho (jaise *Loft*, *Defend*, *Run*).
- **Reset** → sab default par wapas. **Done** → save karke khelna shuru.
Layout phone me save rehta hai.

Multi-touch support hai – ek saath stick aur buttons dabaye ja sakte hain. Har press pe halka vibration.

## Project structure
- `android/` – Android app (Java, koi extra library nahi). Build: `cd android && ./gradlew assembleRelease`
- `pc/dbc14_controller_pc.py` – PC receiver (Python + [vgamepad](https://github.com/yannbouteiller/vgamepad)).
  Source se chalana: `pip install vgamepad` → `python pc/dbc14_controller_pc.py`
- `.github/workflows/build.yml` – APK + Windows EXE build karke GitHub Release banata hai.

## Protocol (TCP 7714, text lines)
`B <A|B|X|Y|LB|RB|BACK|START|LS|RS|UP|DOWN|LEFT|RIGHT> <0|1>` · `T <L|R> <0-255>` · `S <L|R> <x> <y>` (−1…1) · `P` (ping) · `RESET`
