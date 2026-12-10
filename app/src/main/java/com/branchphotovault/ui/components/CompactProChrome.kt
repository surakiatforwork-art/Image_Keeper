package com.branchphotovault.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer

@Composable
internal fun CompactDashboardTitle(title:@Composable ()->Unit,actions:@Composable RowScope.()->Unit={}) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            ProvideTextStyle(MaterialTheme.typography.titleLarge.copy(fontWeight=FontWeight.SemiBold),title)
        }
        actions()
    }
}

/** Compact category row. State-owning long-running components can keep their
 * existing controller outside the expanded content. */
@Composable
internal fun CompactSettingsHeader(title:String,subtitle:String,icon:ImageVector,
    expanded:Boolean,onToggle:()->Unit,enabled:Boolean=true) {
    val scheme=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(12.dp)
    val angle by animateFloatAsState(if(expanded)180f else 0f,tween(200),label="settingsChevron")
    Row(Modifier.fillMaxWidth().clip(shape).background(scheme.surface)
        .border(.7.dp,scheme.outlineVariant,shape).clickable(enabled=enabled,onClick=onToggle)
        .heightIn(min=58.dp).padding(horizontal=10.dp,vertical=8.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(scheme.primaryContainer),
            contentAlignment=Alignment.Center){Icon(icon,null,tint=scheme.primary,modifier=Modifier.size(22.dp))}
        Column(Modifier.weight(1f)) {
            Text(title,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
            Text(subtitle,style=MaterialTheme.typography.bodySmall,color=scheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.KeyboardArrowDown,if(expanded)"ย่อ" else "ขยาย",
            modifier=Modifier.size(22.dp).graphicsLayer{rotationZ=angle},tint=scheme.onSurfaceVariant)
    }
}
@Composable
internal fun CompactSettingsSection(title:String,subtitle:String,icon:ImageVector,content:@Composable ColumnScope.()->Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
        CompactSettingsHeader(title,subtitle,icon,expanded,{expanded=!expanded})
        AnimatedVisibility(expanded) {
            Column(verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
        }
    }
}
