package com.branchphotovault.ui.components
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class CaptureFabMotionTest {
    @Test fun independentUniformChoice() {
        val random=Random(20261211)
        val n=100000
        val counts=IntArray(5)
        var same=0
        repeat(n){
            val hide=chooseCaptureFabMotion(random)
            val show=chooseCaptureFabMotion(random)
            counts[hide.ordinal]++;counts[show.ordinal]++
            if(hide==show)same++
        }
        counts.forEach{assertTrue(it in 39000..41000)}
        assertTrue(same in 19000..21000)
    }
    @Test fun allMotionsHaveExactEndpointsAndInterruptiblePaths() {
        for(motion in CaptureFabMotion.entries){
            val hidden=motion.hidden()
            assertEquals(0f,hidden.alpha,0f)
            assertEquals(FabRest,captureFabPoseAt(FabRest,motion.accent(),hidden,motion.accentAt(),0f))
            val interrupted=captureFabPoseAt(FabRest,motion.accent(),hidden,motion.accentAt(),.55f)
            val resumed=captureFabPoseAt(interrupted,null,FabRest,.5f,0f)
            assertEquals(interrupted,resumed)
            val final=captureFabPoseAt(interrupted,null,FabRest,.5f,1f)
            assertEquals(1f,final.alpha,.0001f)
            assertEquals(0f,final.x,.0001f)
            assertEquals(0f,final.y,.0001f)
            assertEquals(1f,final.scale,.0001f)
        }
    }
}
