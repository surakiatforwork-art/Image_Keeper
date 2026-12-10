package com.branchphotovault.integration
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.branchphotovault.data.local.PhotoEntity
import java.io.File

object GalleryShare {
    fun intent(context:Context,photos:List<PhotoEntity>):Intent {
        require(photos.isNotEmpty() && photos.size<=300) { "แชร์ได้สูงสุด 300 ภาพต่อครั้ง" }
        val uris=ArrayList(photos.map { p ->
            val file=File(p.localMainPath)
            require(file.isFile && file.length()>0) { "ไม่พบไฟล์ภาพ" }
            FileProvider.getUriForFile(context,context.packageName+".ghostshiftshare",file)
        })
        return Intent(if(uris.size==1)Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type="image/jpeg"
            if(uris.size==1)putExtra(Intent.EXTRA_STREAM,uris.first()) else putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris)
            clipData=ClipData.newUri(context.contentResolver,"Image Keeper",uris.first())
            uris.drop(1).forEach{clipData?.addItem(ClipData.Item(it))}
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    fun share(context:Context,photos:List<PhotoEntity>) {
        context.startActivity(Intent.createChooser(intent(context,photos),"แชร์ภาพ"))
    }
}
