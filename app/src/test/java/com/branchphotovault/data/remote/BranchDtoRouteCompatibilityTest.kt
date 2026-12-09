package com.branchphotovault.data.remote

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.*
import org.junit.Test

class BranchDtoRouteCompatibilityTest {
    @Test fun threeColumnAndLegacyPayloadsHaveSameIdentityAndNoRoute() {
        val adapter = Moshi.Builder().add(KotlinJsonAdapterFactory()).build().adapter(BranchDto::class.java)
        val base = """{"account":"LAWSON","branchCode":"P3638","shopName":"Shop","rowNumber":2"""
        val modern = requireNotNull(adapter.fromJson(base + "}")).toEntity("stamp")
        val old = requireNotNull(adapter.fromJson(base + ""","route":4}""")).toEntity("stamp")
        val invalid = requireNotNull(adapter.fromJson(base + ""","route":"legacy"}""")).toEntity("stamp")
        assertEquals(modern, old)
        assertEquals(modern, invalid)
        assertEquals("LAWSON", modern.account)
        assertEquals("P3638", modern.branchCode)
        assertEquals("Shop", modern.shopName)
        assertEquals(2, modern.rowNumber)
        assertNull(modern.currentRoute)
    }
}
