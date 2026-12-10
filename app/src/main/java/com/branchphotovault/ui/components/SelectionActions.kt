package com.branchphotovault.ui.components
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign

internal data class SelectionAction(val icon:ImageVector,val title:String,val click:()->Unit)
@Composable
internal fun SelectionActions(actions:List<SelectionAction>,enabled:Boolean=true) {
    Surface(color=MaterialTheme.colorScheme.surface,tonalElevation=0.dp) {
        Column {
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=6.dp),
                horizontalArrangement=Arrangement.SpaceEvenly) {
                actions.forEach { a ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(enabled=enabled,onClick=a.click)
                        .padding(vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Icon(a.icon,a.title,Modifier.size(24.dp),tint=if(enabled)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Text(a.title,style=MaterialTheme.typography.labelSmall,textAlign=TextAlign.Center,maxLines=1)
                    }
                }
            }
        }
    }
}
