import com.mototube.app.stream.*

fun main() {
    val chat = ChatWindow<Int> { it.toString() }
    var shown = 0
    var changes = 0
    fun append(rows: List<Int>) = chat.append(rows, { removed ->
        check(removed in 1..shown)
        shown -= removed
        check(chat.size == shown)
        changes++
    }, { start, count ->
        check(start == shown && count > 0)
        shown += count
        check(chat.size == shown && shown <= 150)
        changes++
    })
    for (i in 0 until 50000 step 25) {
        val page = (i until i + 25).toList()
        check(append(page))
        val before = changes
        check(!append(page) && changes == before)
        check(chat.remembered == minOf(i + 25, 2048))
        check(chat[shown - 1] == i + 24)
    }
    check(shown == 150 && chat[0] == 49850)
    check(!append(listOf(47952, 49999)))
    check(append((50000 until 55000).toList()))
    check(shown == 150 && chat[0] == 54850 && chat[149] == 54999)
    check(chat.clear() == 150 && chat.remembered == 0)
    shown = 0
    check(append(listOf(1, 1, 1)) && shown == 1)
    check(!append(emptyList()))

    val thermal = ThermalPolicy()
    check(thermal.sample(0, -1, 350) == Heat.NORMAL)
    check(thermal.sample(100, 2, 350) == Heat.WARM)
    check(thermal.sample(200, 3, 350) == Heat.HOT)
    check(thermal.sample(300, 4, 350) == Heat.CRITICAL)
    check(thermal.sample(400, 0, 400) == Heat.CRITICAL)
    check(thermal.sample(10399, 0, 400) == Heat.CRITICAL)
    check(thermal.sample(10400, 0, 400) == Heat.HOT)
    check(thermal.sample(10500, -1, 470) == Heat.CRITICAL)
    check(ThermalPolicy().sample(0, -1, 410) == Heat.WARM)
    check(ThermalPolicy().sample(0, -1, 450) == Heat.HOT)
    check(frameInterval(Heat.NORMAL,false,true,false) == 100)
    check(frameInterval(Heat.NORMAL,false,true,true) == 66)
    check(frameInterval(Heat.NORMAL,true,true,false) == 250)
    check(frameInterval(Heat.HOT,false,false,true) == 250)

    repeat(100) {
        val slot = FrameSlot<Int>()
        check(slot.writable && slot.publish(1))
        check(!slot.writable && !slot.publish(2))
        slot.consume { check(it == 1 && !slot.writable) }
        check(slot.publish(2))
        slot.close()
        slot.close()
        slot.consume { error("stale frame") }
        check(!slot.writable && !slot.publish(3))
    }
    println("Performance OK: 50000 chat messages + 5000 burst, duplicate batches, heat, 100 buffer cycles")
}
