# AA Macro V2 — เวอร์ชัน Android (รองรับทัชสกรีนเต็มรูปแบบ)

เวอร์ชันมือถือ Android (Kotlin Native) สำหรับฟาร์ม **Anime Adventures** แบบ AFK บนทัชสกรีน ครบทุกฟีเจอร์จากเวอร์ชัน PC:

## ฟีเจอร์หลัก
- **รองรับทัชสกรีนเต็มรูปแบบ (`AccessibilityService`)**: แตะวางยูนิต/อัปเกรด + ปัด/ลากจอยสติ๊กซ้ายล่างเดินถอยหลังหลังกด `Replay`
- **แถบลอย Mini HUD + ปุ่มเป้าลอย (`Floating Targets`)**:
  - กด **`＋ จุดแตะ`** เพื่อเพิ่มวงกลมหมายเลข `1, 2, 3...` ลากไปวางบนจุดที่ต้องการวางตัว/อัปเกรด (แตะที่วงกลมเพื่อปรับเวลารอเป็น ms หรือลบจุดได้)
  - กด **`🕹️ จอย`** เพื่อลากตั้งตำแหน่งจอยเดินซ้ายล่างสำหรับเดินถอยหลังหลังกด `Replay`
  - กด **`💾`** บันทึกแยกเป็นไฟล์โปรไฟล์ (`records/*.json`) ได้หลายด่าน
- **ตรวจจับปุ่มอัตโนมัติด้วย Google ML Kit OCR (Offline)**: หาปุ่ม `Yes`, `Start`, `Next`, `Replay` พร้อมตรวจสีพื้นปุ่มอัตโนมัติ (ไม่ต้องจับสีเอง) และหยุดมาโครทันทีถ้า `Next`/`Replay` เด้งขึ้นกลางทาง
- **Auto-Heal (+25% Max HP) & Auto-Buy Texture Gum**: อ่านเลือด `cur/max` (รองรับลูกน้ำ `750/1,200`) กดฮีลก่อนกด `Next` และถ้ายาหมดจะเปิด `Buy Gum / Stadium Shop` → กด `Texture Gum` → กด `Buy` / `Buy 10` → ปิดร้านแล้วกลับมากดฮีลให้เอง
- **สแกน Secret Drop ครบทุกป๊อปอัพ (1–5 ชิ้น)**: นับ `Phantom Page` และ `Zombified Boss Portal` พร้อมส่งแจ้งเตือนเข้า **Discord Webhook เฉพาะตอนได้ Secret Drop** (แนบรูปแคปหน้าจอด้วย)

---

## วิธีบิลด์เป็นไฟล์ `.apk` (เลือกวิธีใดก็ได้)

### วิธีที่ 1: บิลด์ฟรีผ่าน GitHub Actions (ไม่ต้องลง Android Studio!)
1. สร้าง Repository ใหม่บน GitHub (ตั้งเป็น Private ได้)
2. อัปโหลดไฟล์ทั้งหมดในโฟลเดอร์ `AA_Macro_Android/` ขึ้นไป (รวมโฟลเดอร์ `.github/workflows/build-apk.yml`)
3. ไปที่แท็บ **Actions** → รอประมาณ 2 นาที → โหลดไฟล์ **`AA_Macro_V2_Android_APK`** (`app-debug.apk`) ส่งให้เพื่อนติดตั้งได้เลย!

### วิธีที่ 2: บิลด์ด้วย Android Studio บน PC
1. เปิดโฟลเดอร์ `AA_Macro_Android` ด้วย **Android Studio**
2. รอ Gradle Sync เสร็จ แล้วกด **Build → Build Bundle(s) / APK(s) → Build APK(s)**
3. จะได้ไฟล์ที่ `app/build/outputs/apk/debug/app-debug.apk`

---

## วิธีใช้งานบนมือถือ Android
1. ติดตั้ง `app-debug.apk` แล้วเปิดแอป **AA Macro V2**
2. กด **1. เปิดสิทธิ์ Accessibility** → เปิดใช้งาน `AA Macro V2 Touch Engine`
3. กด **2. เปิดสิทธิ์ Overlay** → อนุญาตแสดงทับแอปอื่น
4. กด **▶ 3. เปิดแถบลอย & เริ่มใช้งาน** → กดอนุญาตจับภาพหน้าจอ (MediaProjection)
5. สลับเข้าเกม **Roblox (Anime Adventures)** → กด **`＋ จุดแตะ`** วางจุดวาง/อัปเกรดตัว → กด **`🕹️ จอย`** วางบนจอยซ้ายล่าง → กด **`💾`** → กด **`▶ เล่น`** ได้เลย!
