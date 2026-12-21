import com.mototube.app.data.*
fun main() {
    var n=0
    fun verify(raw:String,own:Boolean,num:Long?,approx:Boolean=false) {
        val expected = num?.let { LikeReading(it,approx) }
        check(StudioRules.parseLikes(raw,own)==expected) { raw }
        n++
    }
    verify("51",true,50)
    verify("50",false,50)
    verify("0",true,0)
    verify("1.2K",true,1200,true)
    verify("1,2 тыс.",true,1200,true)
    verify("1,2 тис.",false,1200,true)
    verify("2K",true,2000,true)
    verify("1.5M",true,1500000,true)
    verify("1,501",true,1500)
    verify("1\u00a0200",false,1200)
    verify("50 likes",false,50)
    verify("1.2",false,null)
    verify("N/A",false,null)
    verify("99999999999999999999999",false,null)
    for(r in listOf(64,128,192,0)) {
        check(StudioRules.audioRates[StudioRules.audioIndex(r)]==if(r==0)128 else r)
        n++
    }
    println("$n tests passed")
}
