package com.branchphotovault.util
import com.branchphotovault.data.local.PhotoEntity
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class GalleryDatesTest {
    private fun photo(id:String,account:String,code:String,time:Long)=PhotoEntity(id,account,code,"Shop",null,"","",time,"2026-10")
    @Test fun newestFirstAndGroupedByLocalDay() {
        val zone=ZoneId.systemDefault()
        val first=LocalDate.of(2026,10,1).atStartOfDay(zone).toInstant().toEpochMilli()
        val second=LocalDate.of(2026,10,2).atStartOfDay(zone).toInstant().toEpochMilli()
        val photos=listOf(photo("old","7-ELEVEN","00497",first),photo("new","CJ MORE","730",second+1000),photo("middle","7-ELEVEN","00497",second))
        val groups=GalleryDates.groups(photos,"",emptySet(),false,second)
        assertEquals(listOf(LocalDate.of(2026,10,2),LocalDate.of(2026,10,1)),groups.keys.toList())
        assertEquals(listOf("new","middle","old"),groups.values.flatten().map{it.id})
        assertEquals(listOf("old"),GalleryDates.groups(photos,"",emptySet(),true,second).values.flatten().map{it.id})
        assertEquals(listOf("middle","old"),GalleryDates.groups(photos,"7-11 497",setOf("7-ELEVEN"),false,second).values.flatten().map{it.id})
        assertEquals(listOf("new"),GalleryDates.groups(photos,"CJ",emptySet(),false,second).values.flatten().map{it.id})
    }
    @Test fun retentionUsesCalendarMonths() {
        val now=LocalDate.of(2026,12,10).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2026,9,10),GalleryDates.day(GalleryDates.cutoff(3,now)))
    }
}
