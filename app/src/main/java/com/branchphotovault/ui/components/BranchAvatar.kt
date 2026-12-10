package com.branchphotovault.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.branchphotovault.LocalAppContainer
import com.branchphotovault.R

internal fun accountLogo(account:String):Int? = when(account) {
    "7-ELEVEN"->R.drawable.account_seven
    "CJ MORE"->R.drawable.account_cj
    "LOTUS'S GO FRESH"->R.drawable.account_lotus
    "MINI BIG C"->R.drawable.account_bigc
    "TOPS DAILY"->R.drawable.account_topsdaily
    "TOPS"->R.drawable.account_tops
    "LAWSON"->R.drawable.account_lawson
    "JIFFY"->R.drawable.account_jiffy
    else->null
}
@Composable
internal fun BranchAvatar(account:String,code:String,modifier:Modifier=Modifier,forceDefault:Boolean=false) {
    val repo=LocalAppContainer.current.branchProfiles
    val flow=remember(repo,account,code){repo.observe(account,code)}
    val profile by flow.collectAsStateWithLifecycle(initialValue=null)
    val logo=accountLogo(account)
    val context=LocalContext.current
    val request=remember(profile){profile?.let {
        val cacheKey=it.file.absolutePath+":"+it.revision
        ImageRequest.Builder(context).data(it.file).memoryCacheKey(cacheKey).diskCacheKey(cacheKey).crossfade(false).build()
    }}
    var failed by remember(request){mutableStateOf(false)}
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(if(logo!=null)Color.White else MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment=Alignment.Center){
        if(logo!=null)Image(painterResource(logo),contentDescription="โลโก้ "+account,modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
        else Icon(Icons.Rounded.Folder,contentDescription=account,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(25.dp))
        if(!forceDefault&&request!=null&&!failed) AsyncImage(model=request,contentDescription="โปรไฟล์สาขา "+code,
            modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop,onError={failed=true})
    }
}
