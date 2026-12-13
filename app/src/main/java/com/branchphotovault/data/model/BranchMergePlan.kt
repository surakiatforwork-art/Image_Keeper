package com.branchphotovault.data.model

/** Read-only plan. No persistence or file changes in Phase 3. */
internal data class BranchMergePlan(
    val account: String,
    val branchCode: String,
    val shopName: String,
    val profileSource: Int
) {
    val key get() = KeeperBranchIdentity.canonical(account,branchCode)
    fun conflicts(a:BranchListItem,b:BranchListItem,all:List<BranchListItem>):Boolean =
        all.any { it.identity()!=a.identity() && it.identity()!=b.identity() &&
            it.identity().account.equals(key.account,true)&&it.identity().branchCode.equals(key.branchCode,true) }
    val valid get()=key.account in setOf("7-ELEVEN","CJ MORE","LOTUS'S GO FRESH","MINI BIG C","TOPS","TOPS DAILY","JIFFY","LAWSON")&&
        key.branchCode.isNotBlank()&&shopName.isNotBlank()&&!shopName.startsWith("=")&&
        key.branchCode.matches(Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,31}"))&&key.branchCode.any { it!='0' }&&
        (key.account!="7-ELEVEN"||key.branchCode.matches(Regex("[0-9]{5}")))
}
internal fun BranchListItem.identity()=KeeperBranchIdentity.canonical(account,branchCode)

internal object BranchMergePlanner {
    fun plan(a:BranchListItem,b:BranchListItem,accountSource:Int,codeSource:Int,nameSource:Int,profileSource:Int):BranchMergePlan {
        val account=if(accountSource==0)a.account else b.account
        val code=if(codeSource==0)a.branchCode else b.branchCode
        val key=KeeperBranchIdentity.canonical(account,code)
        val name=KeeperBranchIdentity.cleanShopName(key.account,key.branchCode,if(nameSource==0)a.shopName else b.shopName)
        return BranchMergePlan(key.account,key.branchCode,name,profileSource)
    }
    fun similarity(a:BranchListItem,b:BranchListItem):Int {
        val x=a.shopName.trim().lowercase()
        val y=b.shopName.trim().lowercase()
        val codeA=a.branchCode.trimStart('0')
        val codeB=b.branchCode.trimStart('0')
        var score=0
        if(x.isNotBlank()&&y.isNotBlank()) {
            if(x==y)score+=100
            else if(minOf(x.length,y.length)>=4&&(x.contains(y)||y.contains(x)))score+=55
        }
        if(codeA.isNotEmpty()&&codeA.equals(codeB,true))score+=70
        else if(codeA.length>=3&&codeA.length==codeB.length) {
            val diff=codeA.indices.count{codeA[it]!=codeB[it]}
            val swap=diff==2&&codeA.toList().sorted()==codeB.toList().sorted()
            if(diff==1||swap)score+=25
        }
        return score
    }
}
