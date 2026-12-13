package com.branchphotovault.data.repository

import android.content.Context
import android.util.AtomicFile
import com.branchphotovault.data.local.PhotoDao
import com.branchphotovault.util.AppConfig
import com.branchphotovault.util.FileStorageManager
import org.json.JSONArray
import java.io.File

/** Records both original and proposed file paths before copying. Recovery never
 * deletes a file referenced by any photo row, regardless of commit outcome. */
internal class MergeStagingJournal(private val context:Context,private val dao:PhotoDao) {
    private val root=File(context.noBackupFilesDir,"keeper_merge_staging")
    private val storage=FileStorageManager(context)
    private fun file(id:String):File {
        require(id.matches(Regex("[a-f0-9]{64}")))
        return File(root,id+".json")
    }
    fun record(id:String,paths:Collection<String>) {
        check(root.isDirectory||root.mkdirs())
        val atomic=AtomicFile(file(id))
        check(!atomic.baseFile.exists()){"Unrecovered staging journal"}
        val json=JSONArray()
        paths.distinct().forEach{json.put(it)}
        val output=atomic.startWrite()
        try {
            output.write(json.toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(output)
        }catch(e:Throwable){atomic.failWrite(output);throw e}
    }
    suspend fun recoverAll(){
        if(!root.isDirectory)return
        val ids=root.listFiles().orEmpty().mapNotNull {
            Regex("^([a-f0-9]{64})[.]json(?:[.]bak)?$").matchEntire(it.name)?.groupValues?.get(1)
        }.distinct()
        for(id in ids)recover(id)
    }
    suspend fun recover(id:String){
        val atomic=AtomicFile(file(id))
        if(!atomic.baseFile.exists()&&!File(atomic.baseFile.path+".bak").exists())return
        val refs=dao.getAllForTransfer().flatMap{listOf(it.localMainPath,it.localThumbPath)}.map{File(it).canonicalFile}.toSet()
        val json=JSONArray(String(atomic.readFully(),Charsets.UTF_8))
        val roots=listOf(AppConfig.FOLDER_PHOTOS,AppConfig.FOLDER_THUMBS,"transfers").map{File(context.filesDir,it).canonicalFile.toPath()}
        var remaining=false
        for(i in 0 until json.length()){
            val raw=json.getString(i)
            val candidate=File(raw)
            if(candidate.isFile&&!java.nio.file.Files.isSymbolicLink(candidate.toPath())&&
                roots.any{candidate.canonicalFile.toPath().startsWith(it)}&&candidate.canonicalFile !in refs){
                storage.deleteFile(raw)
                if(candidate.exists())remaining=true
            }
        }
        if(!remaining)atomic.delete()
    }
}
