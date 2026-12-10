# Google Sheet Template

ไฟล์นี้ใช้เป็น template สำหรับสร้าง Google Sheet ที่เป็น source of truth ของข้อมูลสาขาในแอป `Branch Photo Vault`

## ไฟล์ที่ให้มา

- `GBKK4_List_template.csv`

## วิธีใช้งาน

1. เปิด Google Sheets
2. สร้าง spreadsheet ใหม่
3. ตั้งชื่อ spreadsheet ตามต้องการ เช่น `GBKK4_List`
4. เปลี่ยนชื่อชีตแรกเป็น `GBKK4_List`
5. นำเข้าไฟล์ `GBKK4_List_template.csv`

## โครงสร้างคอลัมน์

- `account`
- `branchCode`
- `shopName`

## หมายเหตุ

- ใช้ `account + branchCode` เป็น key ของสาขา
- `rowNumber` ไม่ต้องสร้างเป็นคอลัมน์ในชีต เพราะเป็นค่าที่ Apps Script คำนวณจากเลขแถวแล้วส่งกลับใน API
- ถ้าต้องการเพิ่มคอลัมน์ภายในภายหลัง ควรให้ 3 คอลัมน์หลักนี้ยังคงอยู่และชื่อเดิมไม่เปลี่ยน
- ถ้าจะให้ Apps Script รองรับการเพิ่มสาขาได้ตรงกับแอป แนะนำให้ใช้ header แถวแรกตรงตามนี้ทุกตัวอักษร

## ข้อมูลตัวอย่าง

มีข้อมูลตัวอย่างให้ 7 แถว เพื่อใช้ทดสอบการ sync ครั้งแรก คุณสามารถลบทิ้งแล้วแทนด้วยข้อมูลจริงได้

## Identity protocol v2 (Keeper ecosystem)

- Keep the existing three headers. Set the branchCode column to Plain text before importing or entering data. Disable automatic conversion of text to numbers when importing CSV, otherwise leading zeroes may disappear.
- For 7-ELEVEN, real numeric branch codes are five digits (e.g. 00056, 00497). Preserve existing all-zero test codes and nonnumeric/long codes; do not truncate. Other accounts retain their existing branch-code format.
- Use CJ MORE rather than CJ. Account + branchCode is the identity. Do not merge other aliases automatically.
- API health reports identityVersion: 2. GET branches without identityVersion remains a raw legacy view until Phase 4 changes the sheet; GET branches with identityVersion=2 returns canonical identities and rawCount, with confirmed duplicate aliases consolidated in the response only. No sheet rows are modified by GET.
- addBranch rejects duplicate canonical identities and writes new codes as text. renameBranch changes only shopName; rejects ambiguous rows until Phase 4 resolves them. Legacy mutation responses return existing raw keys where possible; v2 responses return canonical keys.
- Deployment does not migrate existing rows. Back up device data and sheet and coordinate old-client upgrade before Phase 4; old app versions must not sync canonicalized existing rows after the sheet migration because their local photo keys are not migrated.

- Canonical account policy 2: LOTUS GO FRESH -> LOTUS'S GO FRESH; BIGCMINI -> MINI BIG C. TOPS and TOPS DAILY remain distinct. Existing branch codes other than 7-ELEVEN are preserved.
