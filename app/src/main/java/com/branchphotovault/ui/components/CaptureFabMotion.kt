package com.branchphotovault.ui.components

import kotlin.random.Random

internal enum class CaptureFabMotion { ORBIT, SPRING_POP, DOCK, SIDE_RETREAT, SHAPE_MORPH }
internal fun chooseCaptureFabMotion(random:Random=Random.Default):CaptureFabMotion =
    CaptureFabMotion.entries[random.nextInt(CaptureFabMotion.entries.size)]

/** Offset in dp, radius in dp. All paths finish invisible or exactly at rest. */
internal data class CaptureFabPose(
    val x:Float=0f,val y:Float=0f,val scale:Float=1f,
    val rotation:Float=0f,val alpha:Float=1f,val radius:Float=16f
) {
    fun toward(other:CaptureFabPose,fraction:Float):CaptureFabPose {
        val t=fraction.coerceIn(0f,1f)
        fun lerp(a:Float,b:Float)=a+(b-a)*t
        return CaptureFabPose(lerp(x,other.x),lerp(y,other.y),lerp(scale,other.scale),
            lerp(rotation,other.rotation),lerp(alpha,other.alpha),lerp(radius,other.radius))
    }
}
internal val FabRest=CaptureFabPose()
internal fun CaptureFabMotion.hidden():CaptureFabPose=when(this){
    CaptureFabMotion.ORBIT->CaptureFabPose(84f,46f,.48f,28f,0f)
    CaptureFabMotion.SPRING_POP->CaptureFabPose(scale=0f,alpha=0f)
    CaptureFabMotion.DOCK->CaptureFabPose(y=85f,scale=.12f,alpha=0f)
    CaptureFabMotion.SIDE_RETREAT->CaptureFabPose(x=90f,scale=.85f,alpha=0f)
    CaptureFabMotion.SHAPE_MORPH->CaptureFabPose(scale=.1f,alpha=0f,radius=28f)
}
internal fun CaptureFabMotion.accent():CaptureFabPose=when(this){
    CaptureFabMotion.ORBIT->CaptureFabPose(-9f,-9f,1.06f,-12f)
    CaptureFabMotion.SPRING_POP->CaptureFabPose(scale=1.12f)
    CaptureFabMotion.DOCK->CaptureFabPose(y=66f,scale=.65f)
    CaptureFabMotion.SIDE_RETREAT->CaptureFabPose(x=-8f,scale=.95f)
    CaptureFabMotion.SHAPE_MORPH->CaptureFabPose(scale=.65f,radius=28f)
}
internal fun CaptureFabMotion.accentAt():Float=when(this){
    CaptureFabMotion.DOCK->.65f
    CaptureFabMotion.SHAPE_MORPH->.48f
    else->.25f
}
internal fun captureFabPoseAt(start:CaptureFabPose,middle:CaptureFabPose?,end:CaptureFabPose,split:Float,progress:Float):CaptureFabPose {
    val t=progress.coerceIn(0f,1f)
    return if(middle==null)start.toward(end,t)
    else if(t<split)start.toward(middle,t/split)
    else middle.toward(end,(t-split)/(1f-split))
}
