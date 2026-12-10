package com.branchphotovault.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.ripple
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.branchphotovault.data.model.BranchListItem

/** Photo folder rows matching the approved light/dark gallery mockup. */
@Composable
fun BranchListItemCard(
    branch: BranchListItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onPreview: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .35f
    val accent = when(branch.account) {
        "7-ELEVEN" -> Color(0xFF00845A)
        "CJ MORE" -> Color(0xFFDBAA13)
        "LOTUS'S GO FRESH" -> Color(0xFF00A7A9)
        "MINI BIG C" -> Color(0xFF76A921)
        "TOPS","TOPS DAILY" -> Color(0xFFD84146)
        else -> Color(0xFF6652CA)
    }
    val shape = RoundedCornerShape(12.dp)
    val interaction=remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed).965f else 1f,spring(dampingRatio=.75f,stiffness=500f),label="branchPress")
    Row(
        modifier = modifier.fillMaxWidth()
            .graphicsLayer{scaleX=scale;scaleY=scale}
            .clip(shape)
            .background(colors.surface)
            .border(.7.dp,colors.outlineVariant,shape)
            .clickable(interactionSource=interaction,indication=ripple(),onClick=onClick)
            .padding(horizontal=8.dp, vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)
    ) {
        BranchAvatar(branch.account,branch.branchCode,Modifier.size(44.dp))
        Column(
            modifier=Modifier.weight(1f),
            verticalArrangement=Arrangement.spacedBy(0.dp)
        ) {
            Text(
                branch.branchCode,
                style=MaterialTheme.typography.titleMedium.copy(lineHeight=20.sp,fontSize=17.sp),
                fontWeight=FontWeight.Bold,
                color=colors.primary,
                maxLines=1,overflow=TextOverflow.Ellipsis
            )
            Text(
                branch.shopName,
                style=MaterialTheme.typography.titleSmall.copy(lineHeight=19.sp),
                fontWeight=FontWeight.SemiBold,
                color=colors.onSurface,
                maxLines=1,overflow=TextOverflow.Ellipsis
            )
            Text(branch.account+" · "+branch.photoCount+" รูป",
                style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant,
                maxLines=1,overflow=TextOverflow.Ellipsis)
            branch.latestPhotoAt?.let { at ->
                val context=androidx.compose.ui.platform.LocalContext.current
                val date=remember(at,context){android.text.format.DateFormat.getDateFormat(context).format(java.util.Date(at))}
                Text(date,style=MaterialTheme.typography.labelSmall.copy(lineHeight=14.sp),color=colors.onSurfaceVariant,maxLines=1)
            }
        }
        if(branch.photoCount>0 && branch.latestThumbPath!=null) {
            BranchPhotoStack(branch,onPreview?:onClick)
        }
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription="เปิดสาขา",
            tint=colors.onSurfaceVariant,
            modifier=Modifier.size(20.dp)
        )
    }
}

/** Real, bounded thumbnails; stable per-branch random angles never change on recomposition. */
@Composable
private fun BranchPhotoStack(branch:BranchListItem,onClick:()->Unit) {
    val colors=MaterialTheme.colorScheme
    val seed=(branch.account+"|"+branch.branchCode).hashCode()
    val paths=remember(branch.previewThumbPaths,branch.latestThumbPath,seed) {
        val available=(branch.previewThumbPaths.orEmpty().lineSequence().filter{it.isNotBlank()}.toList()+listOfNotNull(branch.latestThumbPath)).distinct()
        available.take(3+kotlin.random.Random(seed).nextInt(3))
    }
    val poses=remember(seed,paths.size) {
        val random=kotlin.random.Random(seed)
        paths.indices.reversed().map { index->
            val side=if(index%2==0)1 else -1
            val tilt=if(index==0)random.nextInt(-4,5).toFloat() else side*(9+index*3+random.nextInt(0,5)).toFloat()
            val x=if(index==0)0 else side*(4+index*2)
            Triple(index,tilt,x)
        }
    }
    Box(Modifier.size(width=80.dp,height=65.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick=onClick),contentAlignment=Alignment.Center) {
        poses.forEach { (index,tilt,x) ->
            val shape=RoundedCornerShape(5.dp)
            val path=paths[index]
            val context=androidx.compose.ui.platform.LocalContext.current
            val request=remember(path) { coil.request.ImageRequest.Builder(context).data(java.io.File(path)).crossfade(false).build() }
            Box(Modifier.offset(x=x.dp,y=(if(index==0)3 else -index*2).dp)
                .size(width=42.dp,height=49.dp)
                .graphicsLayer{rotationZ=tilt}
                .clip(shape).background(Color.White).border(.7.dp,colors.outlineVariant,shape).padding(2.dp)) {
                coil.compose.AsyncImage(request,contentDescription=if(index==0)"ภาพตัวอย่างสาขา "+paths.size+" ภาพ" else null,
                    contentScale=androidx.compose.ui.layout.ContentScale.Crop,
                    modifier=Modifier.fillMaxSize().clip(RoundedCornerShape(3.dp)))
            }
        }
    }
}
