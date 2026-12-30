import kotlin.math.*
data class Span(val start:Long,val end:Long)
internal fun retained(start:Long,end:Long,cuts:List<Span>):List<Span>{
 var cursor=start.coerceIn(0,end);val result=mutableListOf<Span>()
 for(c in cuts.sortedBy{it.start}){if(c.end<=cursor)continue;if(c.start>=end)break;if(c.start>cursor)result.add(Span(cursor,min(c.start,end)));cursor=max(cursor,c.end).coerceAtMost(end)}
 if(cursor<end)result.add(Span(cursor,end));return result
}
internal fun sourceFrame(spans:List<Span>,played:Long,end:Long):Long{var n=played.coerceAtLeast(0);for(s in spans){val len=s.end-s.start;if(n<len)return s.start+n;n-=len};return end}

fun main(){
 val c=listOf(Span(10,20),Span(30,40));val r=retained(0,50,c);check(r==listOf(Span(0,10),Span(20,30),Span(40,50)));check(sourceFrame(r,10,50)==20L);check(sourceFrame(r,20,50)==40L);check(sourceFrame(r,30,50)==50L);check(retained(15,50,c).first()==Span(20,30));check(retained(0,50,listOf(Span(0,50))).isEmpty());check(retained(0,50,listOf(Span(10,25),Span(20,30)))==listOf(Span(0,10),Span(30,50)));check(retained(0,50,emptyList())==listOf(Span(0,50)));println("8 checks passed")}
