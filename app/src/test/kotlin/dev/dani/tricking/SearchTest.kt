package dev.dani.tricking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SearchTest {
    private val search = shipped.trickSearch()

    /** What people type, and the trick they mean, which must come first. */
    private val meant = """
        Butterfly Twist = b twist, btwist, b-twist, B TWIST, bfly twist, bf twist, buterfly twist, butterfly twst, twist butterfly, butterflytwist, butter fly twist, butterfly twist, butterflly twits, bt
        Butterfly Twist Hyper = b twist hyper, btwist hypper, hyper b twist
        Butterfly Twist Hyperhook = btwist hyperhook, b twist hyper hook, btwist hh, butterfly twist hyperhok
        Butterfly Twist Round = b twist round, btwist rond
        Butterfly Twist Snapu = btwist snapu, b twist snappu
        Double Butterfly Twist = dub b twist, double btwist, dub btwist, dubbtwist, doublebtwist, dbl b twist
        Triple Butterfly Twist = triple b twist, trip btwist
        Butterfly Kick = b kick, bkick, butterfly kik, butterfly kick
        Corkscrew = cork, corks, corkscrew, corkscew, korkscrew, cork screw, corkskrew
        Double Corkscrew = dub cork, doublecork, double corkscrew, dubcork, dbl cork, double cork
        Triple Corkscrew = trip cork, triple cork
        Quad Corkscrew = quad cork
        Corkscrew Round = cork round
        Boxcutter = cork hyperhook, boxcutter, box cutter, cork hh
        Rodeo Corkscrew = rodeo cork
        Grand Master Swipe = gms, grandmaster swipe, grand master swipe, gm swipe
        Grand Master Scoot = gm scoot, grandmaster scoot
        Grand Master Twist = gmt
        Snapu = snapu, snappu, snapuswipe, snapo
        Full Snapu = full snapu, snapu full, full snappu, fullsnapu
        Back Tuck = backflip, back flip, back tuck, backtuck
        Front Tuck = frontflip, front flip, front tuck
        Sideflip = sideflip, side flip
        Full Twist = full, cart full, full twist, cartfull
        Double Full = dub full, double full, dubfull
        Triple Full = trip full, triple full
        Cheat 720 = cheat 7, cheat 720, c7, chet 720, cheat720, cheat 720 kick, 720 cheat
        Cheat 900 = cheat 9, cheat 900, c9, cheat900
        Cheat 1080 = cheat 10, cheat 1080, c10
        Cheat 1260 = cheat 12, c12
        Backside 900 = back 9, backside 9, bs 900, b9, backside900, bakside 900
        540 = 540, 540 kick, 5
        Tornado = tornado, tornado kick, tornadoe, tornato
        Pop 360 = pop 360, pop 3, pop360, p3
        Swing 900 = swing 9, s9, swing900
        Touchdown Raiz = tdr, td raiz, touch down raiz, touchdown raiz, touchdwon raiz, touchdown rise
        Raiz = raiz, riaz, rise, raize, rais
        Sideswipe = sideswipe, side swipe, sideswpe
        Aerial = aerial, ariel, arial, aeriel
        Aerial Twist = aerial twist, atwist, a twist
        Gainer Flash = gainer, gainer flash, gayner
        Gainer Switch = gainer switch, gainer swich
        Gainer Hook = moonkick, moon kick
        Webster = webster, webby, webstre
        Flash Kick = flash kick, flashkick, flash
        Arabian = arabian, arab
        Doubleleg = doubleleg, double leg, dleg, doubleeg
        Doubleleg X-Out = kim do kick, doubleleg xout
        Jackknife = jackknife, jack knife, jacknife, jakknife
        Envergado = envergado, envergardo
        Masterscoot = master scoot, masterscoot
        Masterswipe = master swipe, masterswipe
        Scoot = scoot, skoot
        Cartwheel = cartwheel, cart wheel, cartweel, cart
        Wrap Full = wrap full, wrapfull, rap full
        Tak Full = tak full, takfull
        Hurricane Kick = hurricane, huricane kick
        Parafuso = parafuso, para
        Helicoptero = helicoptero, helicopter, heli
        X-Out = x out, x-out, xout
        E-Kick = e kick, ekick, e-kick
        Illusion Twist = illusion twist, illusion, ilusion twist
        Skip Hook = skip hook, tsunami
        Cheat 720 Twist = cheat 720 twist, raiz twist, cheat 7 twist
        Lotus Doubleleg = lotus
        Spyder = spyder, spider
        Rocketboi = rocketboi, rocket boy, rocketboy
        Popcorn = popcorn, pop corn
        Full-In Back-Out = full in back out, full in
        Valdez = valdez, valdes
        Gumbi = gumbi, gumby
        Sailor Moon = sailor moon, sailormoon
        Double Full Shuriken Hyperhook Turbo = dub full shuriken hyperhook turbo
    """.trimIndent().lines().flatMap { line ->
        val (name, queries) = line.split(" = ")
        queries.split(", ").map { it to name }
    }

    @Test fun `what people type finds the trick they mean`() {
        val wrong = meant.mapNotNull { (query, name) ->
            val found = search.find(query).map { it.name }
            if (found.firstOrNull() == name) null else "\"$query\": wanted $name, got ${found.take(4)}"
        }
        if (wrong.isNotEmpty()) fail("${wrong.size} of ${meant.size}:\n" + wrong.joinToString("\n"))
    }

    @Test fun `a nickname may be misspelt or half typed too`() {
        val meant = mapOf(
            "bakflip" to "Back Tuck", "backfilp" to "Back Tuck", "backfli" to "Back Tuck", "frontflp" to "Front Tuck", "moonkik" to "Gainer Hook",
            "ariell" to "Aerial", "arie" to "Aerial", "helicoptr" to "Helicoptero", "flashkik" to "Flash Kick", "whackknif" to "Wackknife",
        )
        assertEquals(meant, meant.mapValues { (query, _) -> search.find(query).firstOrNull()?.name })
    }

    @Test fun `more than one of a trick is still that trick`() {
        for (one in listOf("b twist", "btwist", "butterfly twist", "gainer", "cork", "aerial", "webster", "cheat 900", "full twist"))
            assertEquals("${one}s", search.find(one).first().name, search.find(one + "s").first().name)
    }

    @Test fun `every trick is found first by its own name`() {
        val wrong = shipped.tricks.filter { search.find(it.name).firstOrNull() != it }
        assertEquals(emptyList<String>(), wrong.map { "${it.name}: ${search.find(it.name).firstOrNull()?.name}" })
    }

    @Test fun `the plain trick comes before its variations`() {
        val found = search.find("butterfly twist").map { it.name }
        assertEquals("Butterfly Twist", found.first())
        assertTrue("Butterfly Twist Hyperhook" in found && "Double Butterfly Twist" in found)
        assertTrue("Corkscrew" !in found && "Full Twist" !in found)
    }

    @Test fun `the trick stays in sight while its name is typed`() {
        for (name in listOf("butterfly twist", "corkscrew", "touchdown raiz", "cheat 900", "gainer switch")) {
            for (n in 4..name.length) {
                val found = search.find(name.take(n)).take(8).map { it.name.lowercase() }
                assertTrue("\"${name.take(n)}\" gives $found", name in found)
            }
        }
    }

    @Test fun `nothing typed gives everything, in the site's order`() {
        for (query in listOf("", "   ", "!?…", "🤸")) assertEquals(query, shipped.tricks, search.find(query))
    }

    @Test fun `nonsense gives nothing`() {
        for (query in listOf("zzzqqq", "фляк", "qwxz vvv")) assertEquals(query, emptyList<Trick>(), search.find(query))
    }

    @Test fun `a category narrows the list and any search`() {
        val inside = search.find("") { it.category == "Inside Tricks" }
        assertTrue(inside.isNotEmpty() && inside.all { it.category == "Inside Tricks" })
        assertEquals("Butterfly Twist", search.find("b twist") { it.category == "Inside Tricks" }.first().name)
        assertEquals(emptyList<Trick>(), search.find("cork") { it.category == "Inside Tricks" })
    }

    @Test fun `the glossary is searched the same way`() {
        val terms = shipped.termSearch()
        val meant = mapOf(
            "hypper" to "Hyper", "snappu" to "Snapu", "hyper" to "Hyper", "swing thru" to "Swingthrough", "shurikin" to "Shuriken", "dom" to "DOM",
            "miss leg" to "Missleg", "hyperhook" to "Hook, hyperhook", "gyro" to "Gyro, kyro", "kyro" to "Gyro, kyro", "reverse pop" to "Reverse-pop",
            "mcdirty" to "McDirty", "vanish" to "Vanish", "wrap" to "Wrap", "carry through" to "Carrythrough", "front side" to "Frontside",
        )
        for ((query, term) in meant) assertEquals(query, term, terms.find(query).firstOrNull()?.term)
    }

    /** Milliseconds for the quickest of a few times, so that what else the computer does doesn't count. */
    private fun cost(work: () -> Unit) = (1..5).minOf {
        val start = System.nanoTime()
        work()
        (System.nanoTime() - start) / 1e6
    }

    @Test fun `a long paste does not stall it`() {
        val cost = cost {
            search.find("butterfly twist hyperhook ".repeat(400))
            search.find("x".repeat(20_000))
        }
        assertTrue("$cost ms", cost < 500)
    }

    @Test fun `a search takes a few milliseconds`() {
        val queries = meant.map { it.first }
        val each = cost { queries.forEach { search.find(it) } } / queries.size
        println("%.2f ms a search".format(each))
        assertTrue("$each ms", each < 10)
    }
}
