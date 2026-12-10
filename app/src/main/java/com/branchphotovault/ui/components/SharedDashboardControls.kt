package com.branchphotovault.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.branchphotovault.ui.screens.GallerySearchDock

@Composable
internal fun SharedDashboardSearch(visible:Boolean,value:String,onValueChange:(String)->Unit,keyboardVisible:Boolean) {
    AnimatedVisibility(
        visible=visible,
        enter=slideInVertically(tween(300, easing=FastOutSlowInEasing)){it}+fadeIn(tween(220))+
            expandVertically(tween(300),expandFrom=Alignment.Bottom),
        exit=slideOutVertically(tween(300,easing=FastOutSlowInEasing)){it}+fadeOut(tween(220))+
            shrinkVertically(tween(300),shrinkTowards=Alignment.Bottom)
    ){
        GallerySearchDock(value,onValueChange,keyboardVisible,enabled=visible)
    }
}

/** One camera control for all dashboard pages. Random only on a visibility edge.
 * A cancelled animation starts the next path from the actual last rendered pose.
 */
@Composable
internal fun SharedCaptureFab(visible:Boolean,onCapture:()->Unit,modifier:Modifier=Modifier) {
    var pose by remember { mutableStateOf(if(visible)FabRest else CaptureFabMotion.SPRING_POP.hidden()) }
    var previous by remember { mutableStateOf(visible) }
    LaunchedEffect(visible) {
        if(previous==visible)return@LaunchedEffect
        previous=visible
        val motion=chooseCaptureFabMotion()
        val current=pose
        val atRest=current==FabRest
        val fullyHidden=current.alpha<=.001f
        val start=if(visible&&fullyHidden)motion.hidden() else current
        val end=if(visible)FabRest else motion.hidden()
        val middle=if((visible&&fullyHidden)||(!visible&&atRest))motion.accent() else null
        val split=if(visible)1f-motion.accentAt() else motion.accentAt()
        pose=start
        animate(initialValue=0f,targetValue=1f,
            animationSpec=tween(durationMillis=if(visible)420 else 350,easing=FastOutSlowInEasing)) { value,_ ->
            pose=captureFabPoseAt(start,middle,end,split,value)
        }
        pose=end
    }
    // Keep the animation state at this one location; do not retain an invisible hit target.
    if(visible||pose.alpha>0f) {
        val shape=RoundedCornerShape(pose.radius.dp)
        val scheme=MaterialTheme.colorScheme
        Surface(
            onClick=onCapture,enabled=visible,
            color=if(scheme.background.luminance()<.35f)androidx.compose.ui.graphics.Color(0xFF7540CF) else scheme.primary,
            contentColor=androidx.compose.ui.graphics.Color.White,
            shape=shape,shadowElevation=6.dp,tonalElevation=6.dp,
            modifier=modifier.size(56.dp).graphicsLayer{
                translationX=pose.x.dp.toPx()
                translationY=pose.y.dp.toPx()
                scaleX=pose.scale;scaleY=pose.scale
                rotationZ=pose.rotation
                alpha=pose.alpha
            }.then(if(visible)Modifier else Modifier.clearAndSetSemantics{})
        ){
            Box(contentAlignment=Alignment.Center){
                Icon(Icons.Rounded.CameraAlt,"ถ่ายภาพก่อนเลือกสาขา",Modifier.size(24.dp))
            }
        }
    }
}
