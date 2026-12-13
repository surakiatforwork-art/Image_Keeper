package com.branchphotovault.integration
import org.junit.Assert.*
import org.junit.Test
class StoreContextLinkTest {
    @Test fun exactCanonicalIdentity() {
        val req=StoreContextLink.parse("imagekeeper://branch?v=1&account=7-ELEVEN&branchCode=497&source=sme-cvs")!!
        assertEquals("00497",req.key.branchCode)
        assertEquals("sme-cvs",req.source)
        assertEquals("CJ MORE",StoreContextLink.parse(StoreContextLink.create("CJ","730")!!)!!.key.account)
        assertEquals("TOPS DAILY",StoreContextLink.parse(StoreContextLink.create("TOPS DAILY","497")!!)!!.key.account)
        assertEquals("TOPS",StoreContextLink.parse(StoreContextLink.create("TOPS","497")!!)!!.key.account)
    }
    @Test fun acceptsCvsRequestIdWithoutChangingIdentity(){
        val raw="imagekeeper://branch?v=1&source=phantom-cvs&requestId=abc12345&account=7-ELEVEN&branchCode=497&shopName=Test"
        assertEquals("00497",StoreContextLink.parse(raw)!!.key.branchCode)
        assertEquals("abc12345",StoreContextLink.parse(raw)!!.requestId)
        assertNull(StoreContextLink.parse(raw.replace("abc12345","?")))
        assertNull(StoreContextLink.parse(raw.replace("phantom-cvs","invalid")))
    }
    @Test fun creationRequiresValidCvsNameButLegacyNavigationStillWorks() {
        val base="imagekeeper://branch?v=1&account=7-ELEVEN&branchCode=497&source=sme-cvs"
        assertNull(StoreContextLink.parse(base)!!.creationName)
        val named=base+"&shopName="+java.net.URLEncoder.encode("00497 หมู่บ้านกฤษดานคร","UTF-8")
        assertEquals("หมู่บ้านกฤษดานคร",StoreContextLink.parse(named)!!.creationName)
        assertNull(StoreContextLink.parse(base+"&shopName=%3D1%2B1")!!.creationName)
        assertNull(StoreContextLink.parse(base+"&shopName=%23VALUE%21")!!.creationName)
        assertNull(StoreContextLink.parse(named.replace("sme-cvs","keeper"))!!.creationName)
        assertNull(StoreContextLink.parse(base+"&shopName=+")!!.creationName)
    }
    @Test fun rejectInvalidAndAmbiguous() {
        assertNull(StoreContextLink.create("CJ MORE","#VALUE!"))
        assertNull(StoreContextLink.create("7-ELEVEN","0"))
        assertNull(StoreContextLink.parse("imagekeeper://branch?v=1&account=7-ELEVEN&branchCode=497&branchCode=123"))
        assertNull(StoreContextLink.parse("imagekeeper://branch?v=2&account=CJ&branchCode=730"))
        assertNull(StoreContextLink.parse("https://branch?v=1&account=CJ&branchCode=730"))
        assertNull(StoreContextLink.parse("imagekeeper://branch?v=1&account=CJ&branchCode=730&action=delete"))
    }
}
