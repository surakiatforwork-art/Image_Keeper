package com.branchphotovault.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.util.AtomicFile
import androidx.exifinterface.media.ExifInterface
import com.branchphotovault.data.model.KeeperBranchIdentity
import com.branchphotovault.data.local.BranchDao
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest

/** Local, independent display metadata. Never rewrites a branch or a gallery image. */
class BranchProfileRepository(
    context:Context, private val branches:BranchDao,
    private val root:File=File(context.filesDir,"branch_profiles")
) {
    private val app=context.applicationContext
    private val mutex=Mutex()
    private val files=MutableStateFlow<Map<String,Long>>(emptyMap())
    private var loaded=false
    data class Profile(val file:File,val revision:Long)
    companion object {
        internal fun key(account:String,code:String):String {
            val k=KeeperBranchIdentity.canonical(account,code)
            val material=k.account.length.toString()+":"+k.account+k.branchCode.length+":"+k.branchCode
            return MessageDigest.getInstance("SHA-256").digest(material.toByteArray(Charsets.UTF_8))
                .joinToString(""){"%02x".format(it)}
        }
    }
    private fun loadLocked() {
        if(loaded)return
        files.value=root.listFiles()?.filter{it.isFile && it.name.matches(Regex("[a-f0-9]{64}[.]jpg")) && it.length()>0}
            ?.associate{it.nameWithoutExtension to it.lastModified()}.orEmpty()
        loaded=true
    }
    fun observe(account:String,code:String):Flow<Profile?> {
        val id=key(account,code)
        return flow {
            withContext(Dispatchers.IO){mutex.withLock{loadLocked()}}
            emitAll(files.map{m->m[id]?.let{Profile(File(root,id+".jpg"),it)}}.distinctUntilChanged())
        }
    }
    private suspend fun verify(account:String,code:String) {
        val k=KeeperBranchIdentity.canonical(account,code)
        require(branches.getBranch(k.account,k.branchCode)!=null){"ไม่พบสาขา"}
    }
    suspend fun set(account:String,code:String,uri:Uri) = withContext(Dispatchers.IO) {
        mutex.withLock {
            loadLocked()
            verify(account,code)
            val id=key(account,code)
            check(root.isDirectory||root.mkdirs()){"ไม่สามารถสร้างพื้นที่จัดเก็บโปรไฟล์"}
            val bitmap=decode(uri)
            try {
                val side=minOf(bitmap.width,bitmap.height)
                require(side>0){"ไม่สามารถอ่านรูปภาพ"}
                val cropped=Bitmap.createBitmap(bitmap,(bitmap.width-side)/2,(bitmap.height-side)/2,side,side)
                val scaled=if(side>512)Bitmap.createScaledBitmap(cropped,512,512,true) else cropped
                val atomic=AtomicFile(File(root,id+".jpg"))
                val output=atomic.startWrite()
                try {
                    check(scaled.compress(Bitmap.CompressFormat.JPEG,92,output)){"บันทึกโปรไฟล์ไม่สำเร็จ"}
                    atomic.finishWrite(output)
                }catch(e:Throwable){atomic.failWrite(output);throw e}
                finally {
                    if(scaled!==cropped && scaled!==bitmap)scaled.recycle()
                    if(cropped!==bitmap)cropped.recycle()
                }
                val revision=maxOf(System.currentTimeMillis(),(files.value[id]?:0L)+1)
                files.value=files.value+(id to revision)
            }finally{bitmap.recycle()}
        }
    }
    suspend fun clear(account:String,code:String)=withContext(Dispatchers.IO) {
        mutex.withLock {
            loadLocked();verify(account,code)
            val id=key(account,code)
            val file=File(root,id+".jpg")
            AtomicFile(file).delete()
            check(!file.exists()){"ลบโปรไฟล์ไม่สำเร็จ"}
            files.value=files.value-id
        }
    }
    /** Called only after the gallery transaction commits; old profile bytes remain until the target is durable. */
    internal suspend fun applyMergeProfile(a:com.branchphotovault.data.model.CanonicalBranchKey,
        b:com.branchphotovault.data.model.CanonicalBranchKey,target:com.branchphotovault.data.model.CanonicalBranchKey,
        source:Int)=withContext(Dispatchers.IO){
        mutex.withLock {
            loadLocked()
            val targetId=key(target.account,target.branchCode)
            val sourceId=when(source){0->key(a.account,a.branchCode);1->key(b.account,b.branchCode);else->null}
            val input=sourceId?.let{File(root,it+".jpg")}
            val targetFile=File(root,targetId+".jpg")
            if(sourceId!=targetId){
                if(input?.isFile==true){
                    check(root.isDirectory||root.mkdirs())
                    val atomic=AtomicFile(targetFile)
                    val out=atomic.startWrite()
                    try{input.inputStream().use{it.copyTo(out)};atomic.finishWrite(out)}
                    catch(e:Throwable){atomic.failWrite(out);throw e}
                    files.value=files.value+(targetId to maxOf(System.currentTimeMillis(),(files.value[targetId]?:0L)+1))
                }else {
                    AtomicFile(targetFile).delete()
                    files.value=files.value-targetId
                }
            }
            // Retain retired profile originals as recovery copies; they are no longer listed.
        }
    }
    private fun decode(uri:Uri):Bitmap {
        require(uri.scheme=="content"||uri.scheme=="file"){"ไม่รองรับแหล่งภาพ"}
        if(Build.VERSION.SDK_INT>=28) {
            val source=if(uri.scheme=="file")ImageDecoder.createSource(File(requireNotNull(uri.path)))
                else ImageDecoder.createSource(app.contentResolver,uri)
            return ImageDecoder.decodeBitmap(source){decoder,info,_->
                decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                val max=maxOf(info.size.width,info.size.height)
                require(max>0)
                val factor=minOf(1.0,1024.0/max)
                decoder.setTargetSize((info.size.width*factor).toInt().coerceAtLeast(1),(info.size.height*factor).toInt().coerceAtLeast(1))
            }
        }
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        app.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,bounds)}
        require(bounds.outWidth>0&&bounds.outHeight>0){"ไม่สามารถอ่านรูปภาพ"}
        var sample=1
        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1024)sample*=2
        val bitmap=app.contentResolver.openInputStream(uri)?.use{
            BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=sample})
        }?:error("ไม่สามารถอ่านรูปภาพ")
        val orientation=runCatching{app.contentResolver.openInputStream(uri)?.use{ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION,1)}?:1}.getOrDefault(1)
        val matrix=Matrix()
        when(orientation){
            2->matrix.setScale(-1f,1f)
            3->matrix.setRotate(180f)
            4->matrix.setScale(1f,-1f)
            5->{matrix.setRotate(90f);matrix.postScale(-1f,1f)}
            6->matrix.setRotate(90f)
            7->{matrix.setRotate(270f);matrix.postScale(-1f,1f)}
            8->matrix.setRotate(270f)
        }
        if(matrix.isIdentity)return bitmap
        return Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true).also{if(it!==bitmap)bitmap.recycle()}
    }
}
