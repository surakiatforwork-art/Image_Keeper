package com.branchphotovault.data.repository

import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

// Retain only the last 66 KiB of the raw stream, so a missing ZIP directory
// cannot pass as a successful restore merely because all local entries exist.
internal class ArchiveTail(input: InputStream) : FilterInputStream(input) {
    private val tail = ByteArray(66 * 1024)
    private var cursor = 0
    var bytesRead = 0L
        private set
    override fun read(): Int {
        val value = super.read()
        if(value >= 0) {
            tail[cursor] = value.toByte(); cursor = (cursor + 1) % tail.size; bytesRead++
        }
        return value
    }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b,off,len)
        if(n > 0) {
            val keep = minOf(n, tail.size)
            val start = (cursor + n - keep) % tail.size
            val first = minOf(keep,tail.size-start)
            b.copyInto(tail,start,off+n-keep,off+n-keep+first)
            if(first < keep) b.copyInto(tail,0,off+n-keep+first,off+n)
            cursor = (cursor+n)%tail.size
            bytesRead += n
        }
        return n
    }
    fun validateEnd(entries: Int) {
        val length=minOf(bytesRead,tail.size.toLong()).toInt()
        val start=(cursor-length+tail.size)%tail.size
        val b=ByteArray(length){tail[(start+it)%tail.size]}
        fun u16(i:Int)=(b[i].toInt() and 255) or ((b[i+1].toInt() and 255) shl 8)
        fun u32(i:Int)=u16(i).toLong() or (u16(i+2).toLong() shl 16)
        fun u64(i:Int):Long {
            val hi=u32(i+4);require(hi<=Int.MAX_VALUE.toLong()){"Invalid ZIP64 size."}
            return u32(i) or (hi shl 32)
        }
        val e=(length-22 downTo maxOf(0,length-22-65535)).firstOrNull { u32(it)==0x06054b50L && it+22+u16(it+20)==length }
            ?: error("ZIP end record missing or truncated.")
        require(u16(e+4)==0 && u16(e+6)==0 && u16(e+8)==u16(e+10)){"Multi-volume ZIP unsupported."}
        val n=u16(e+10)
        val size=u32(e+12);val offset=u32(e+16)
        val endOffset=bytesRead-length+e
        val locator=e-20
        if(locator>=0 && u32(locator)==0x07064b50L) {
            require(u32(locator+4)==0L && u32(locator+16)==1L){"Multi-volume ZIP64 unsupported."}
            val zOffset=u64(locator+8)
            val relative=zOffset-(bytesRead-length)
            require(relative in 0L..(locator-56).toLong()) { "ZIP64 record outside expected tail." }
            val z=relative.toInt()
            require(z in 0..(locator-56) && u32(z)==0x06064b50L && u64(z+4)==(locator-z-12).toLong()){"Invalid ZIP64 directory."}
            require(u32(z+16)==0L && u32(z+20)==0L && u64(z+24)==entries.toLong() && u64(z+32)==entries.toLong()){"ZIP64 entry count mismatch."}
            val zs=u64(z+40);val zo=u64(z+48)
            require(zs<=zOffset && zo==zOffset-zs){"Invalid ZIP64 directory bounds."}
        } else {
            require(n==entries && size<=endOffset && offset==endOffset-size){"ZIP directory count or bounds mismatch."}
        }
    }
}

internal class BackupZipReader(input: InputStream, private val check: () -> Unit) : AutoCloseable {
    private val tail=ArchiveTail(input)
    private val buffered=tail.buffered(256*1024)
    private val zip=ZipInputStream(buffered)
    private val buffer=ByteArray(256*1024)
    val bytesRead get()=tail.bytesRead
    var lastCrc = -1L
        private set

    fun manifest(): ByteArray {
        require(zip.nextEntry?.name=="manifest.json"){"Select a Keeper transfer ZIP."}
        return ByteArrayOutputStream().also { copy(it,32L*1024*1024) }.toByteArray()
    }
    fun image(index:Int,variant:Int,output:OutputStream?, progress:(Long)->Unit = {}): Long {
        check()
        val entry=requireNotNull(zip.nextEntry) { "Incomplete photo archive." }
        require(entry.name=="photos/$index-$variant.jpg"){"Incomplete or invalid photo archive."}
        return copy(output,100L*1024*1024,progress).also {
            require(it>0 && entry.crc>=0){"Empty or invalid image in archive."}
            lastCrc=entry.crc
        }
    }
    private fun copy(output:OutputStream?,limit:Long,progress:(Long)->Unit = {}):Long {
        var total=0L
        while(true) {
            check()
            val count=zip.read(buffer)
            if(count<0) break
            total+=count
            require(total<=limit){"Archive entry is too large."}
            output?.write(buffer,0,count)
            progress(total)
        }
        zip.closeEntry() // validates CRC/size before advancing
        return total
    }
    fun finish(photoCount:Int) {
        check()
        require(zip.nextEntry==null){"Unexpected entries in archive."}
        // ZipInputStream stops at the central directory; drain underlying stream to EOF.
        // Bytes pushed back inside ZipInputStream have already been counted by ArchiveTail.
        while(true) {
            check()
            if(buffered.read(buffer)<0) break
        }
        tail.validateEnd(1+2*photoCount)
        check()
    }
    override fun close()=zip.close()
}
