package com.branchphotovault.util
import com.branchphotovault.data.local.PhotoEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale
internal object GalleryDates {
    fun cutoff(months:Int, now:Long=System.currentTimeMillis()):Long =
        Calendar.getInstance().apply { timeInMillis=now;add(Calendar.MONTH,-months.coerceAtLeast(1)) }.timeInMillis
    fun day(time:Long,zone:ZoneId=ZoneId.systemDefault()):LocalDate =
        Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    fun groups(photos:List<PhotoEntity>,query:String,accounts:Set<String>,expired:Boolean,cutoff:Long):Map<LocalDate,List<PhotoEntity>> {
        val terms=SearchTerms.parse(query)
        val zone=ZoneId.systemDefault()
        return photos.asSequence().filter { p ->
            (accounts.isEmpty()||p.account in accounts) && (!expired||p.createdAt<cutoff) &&
            terms.size<=64 && terms.all { term ->
                if(term.account!=null) p.account==term.account
                else {
                    val t=term.text
                    val code=p.branchCode.lowercase(Locale.ROOT)
                    code.contains(t) || (p.account=="7-ELEVEN" && t.all{it in '0'..'9'} &&
                        t.trimStart('0').isNotEmpty() && code.trimStart('0')==t.trimStart('0')) ||
                        p.shopName.contains(t,true) || p.tag.orEmpty().contains(t,true) ||
                        p.note.orEmpty().contains(t,true) || (!t.all{it in '0'..'9'} && p.account.contains(t,true))
                }
            }
        }.sortedWith(compareByDescending<PhotoEntity>{it.createdAt}.thenBy{it.id}).groupBy { day(it.createdAt,zone) }
    }
}
