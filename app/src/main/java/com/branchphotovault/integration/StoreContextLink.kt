package com.branchphotovault.integration

import com.branchphotovault.data.model.CanonicalBranchKey
import com.branchphotovault.data.model.KeeperBranchIdentity
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** V1 store context. External input is a navigation request, never a write. */
object StoreContextLink {
    private val accounts = setOf("7-ELEVEN","CJ MORE","LOTUS'S GO FRESH","MINI BIG C","TOPS","TOPS DAILY","JIFFY","LAWSON")
    private val allowed = setOf("v","account","branchCode","source","project","sheet","storeId","shopName","requestId")
    data class Request(val key: CanonicalBranchKey, val source: String?,val requestId:String?=null)
    fun parse(raw: String): Request? = runCatching {
        require(raw.length <= 4096)
        val uri = URI(raw)
        require(uri.scheme == "imagekeeper" && uri.rawAuthority == "branch" &&
            uri.rawPath.orEmpty().isEmpty() && uri.rawFragment == null)
        val fields = linkedMapOf<String,String>()
        for (part in requireNotNull(uri.rawQuery).split('&')) {
            val kv = part.split('=',limit=2)
            require(kv.size == 2 && kv[0] in allowed && !fields.containsKey(kv[0]))
            val value = URLDecoder.decode(kv[1],"UTF-8")
            require(value.length <= 512 && value.none { it.isISOControl()||it=='\uFFFD' })
            fields[kv[0]] = value
        }
        require(fields["v"] == "1")
        val key = KeeperBranchIdentity.canonical(requireNotNull(fields["account"]),requireNotNull(fields["branchCode"]))
        require(key.account in accounts && key.branchCode.matches(Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,31}")))
        require(key.branchCode.any { it != '0' })
        if (key.account == "7-ELEVEN") require(key.branchCode.matches(Regex("[0-9]{5}")))
        val source=fields["source"]
        require(source==null||source in setOf("phantom-cvs","sme-cvs","ghostshift","keeper"))
        val requestId=fields["requestId"]
        require(requestId==null||requestId.matches(Regex("[A-Za-z0-9_-]{8,80}")))
        Request(key,source,requestId)
    }.getOrNull()
    fun create(account: String, code: String): String? {
        val key=KeeperBranchIdentity.canonical(account,code)
        fun enc(s:String)=URLEncoder.encode(s,"UTF-8")
        val url="imagekeeper://branch?v=1&account="+enc(key.account)+"&branchCode="+enc(key.branchCode)+"&source=keeper"
        return url.takeIf { parse(it)!=null }
    }
}
