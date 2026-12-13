package com.branchphotovault.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.branchphotovault.data.repository.RetiredBranchException

@Composable
internal fun RestoreBranchDialog(account:String,code:String,name:String,retired:RetiredBranchException,
    busy:Boolean,error:String?,onDismiss:()->Unit,onOpen:()->Unit,onRestore:(String)->Unit){
    var confirming by remember(retired){mutableStateOf(false)}
    var pin by remember(retired){mutableStateOf("")}
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},
        properties=androidx.compose.ui.window.DialogProperties(dismissOnBackPress=!busy,dismissOnClickOutside=false),
        title={Text(if(confirming)"สร้างเป็นสาขาใหม่" else "สาขานี้เคยถูกผสานแล้ว")},
        text={Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text("$account · $code\n$name",style=MaterialTheme.typography.titleMedium)
            retired.target?.let { target ->
                HorizontalDivider()
                Text("ผสานไว้ที่",style=MaterialTheme.typography.labelMedium)
                Text("${target.account} · ${target.branchCode}\n${target.shopName}")
            }
            Text(if(confirming)"โฟลเดอร์ใหม่จะไม่มีภาพเดิม ภาพที่ผสานไว้จะอยู่ที่สาขาปลายทาง กรุณายืนยันด้วย PIN ของผู้ดูแล"
                else "สามารถเปิดสาขาปลายทาง หรือใช้รหัสเดิมสร้างสาขาใหม่ได้ โดยไม่ย้อนคืนภาพที่ผสานไปแล้ว")
            if(retired.operationId==null)Text("กรุณาอัปเดต Apps Script ให้รองรับการสร้างสาขากลับมา",color=MaterialTheme.colorScheme.error)
            if(confirming)OutlinedTextField(pin,{pin=it.filter{c->c in '0'..'9'}.take(6)},label={Text("PIN 6 หลัก")},
                singleLine=true,enabled=!busy,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword),
                visualTransformation=PasswordVisualTransformation(),supportingText={Text("${pin.length}/6")},modifier=Modifier.fillMaxWidth())
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(when(it){
                "MERGE_AUTH_REQUIRED"->"PIN ไม่ถูกต้อง"
                "MERGE_PIN_LOCKED"->"ระบบพักการยืนยัน 5 นาที กรุณาลองใหม่"
                "MERGE_PIN_NOT_CONFIGURED"->"ผู้ดูแลยังไม่ได้ตั้ง PIN"
                "MERGE_SERVICE_NOT_ENABLED"->"Backend ยังไม่เปิด Google Sheets API"
                "RESTORE_SYNC_REQUIRED"->"ข้อมูลเปลี่ยนแปลง กรุณาซิงค์ก่อนลองใหม่"
                "RESTORE_LOCAL_PHOTOS_REMAIN"->"ยังมีภาพเก่าที่ต้องจัดการ ไม่สามารถสร้างสาขาใหม่ได้"
                else->"ดำเนินการไม่สำเร็จ กรุณาซิงค์และตรวจสอบอีกครั้ง"
            },color=MaterialTheme.colorScheme.error) }
            if(!confirming&&retired.target!=null)OutlinedButton(onClick=onOpen,enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("เปิดสาขาที่ผสานไว้")}
        }},
        confirmButton={Button(enabled=!busy&&retired.operationId!=null&&(!confirming||pin.length==6),
            onClick={if(confirming){val value=pin;pin="";onRestore(value)}else confirming=true}){
            Text(if(confirming)"ยืนยันสร้างสาขา" else "สร้างเป็นสาขาใหม่")
        }},
        dismissButton={TextButton(onClick={if(confirming){confirming=false;pin=""}else onDismiss()},enabled=!busy){Text(if(confirming)"ย้อนกลับ" else "ยกเลิก")}})
}
