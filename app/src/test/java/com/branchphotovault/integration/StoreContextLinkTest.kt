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
    @Test fun rejectInvalidAndAmbiguous() {
        assertNull(StoreContextLink.create("CJ MORE","#VALUE!"))
        assertNull(StoreContextLink.create("7-ELEVEN","0"))
        assertNull(StoreContextLink.parse("imagekeeper://branch?v=1&account=7-ELEVEN&branchCode=497&branchCode=123"))
        assertNull(StoreContextLink.parse("imagekeeper://branch?v=2&account=CJ&branchCode=730"))
        assertNull(StoreContextLink.parse("https://branch?v=1&account=CJ&branchCode=730"))
        assertNull(StoreContextLink.parse("imagekeeper://branch?v=1&account=CJ&branchCode=730&action=delete"))
    }
}
