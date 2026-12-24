package tv.nextv.core.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.nextv.core.model.StreamQuality

class QualitySwitcherTest {

    private var now = 0L
    private val fhd = QualityOption(1, StreamQuality.FHD)
    private val hd = QualityOption(2, StreamQuality.HD)
    private val sd = QualityOption(3, StreamQuality.SD)
    private val low = QualityOption(4, StreamQuality.LOW)

    private fun switcher(initial: Long = 1, enabled: Boolean = true, options: List<QualityOption> = listOf(sd, fhd, low, hd)) =
        QualitySwitcher(options, initial, enabled, clock = { now })

    @Test
    fun `ladder is ordered from best to worst`() {
        assertEquals(listOf(fhd, hd, sd, low), switcher().ladder)
    }

    @Test
    fun `errors step down one quality at a time and never leave the channel`() {
        val switcher = switcher()

        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.ERROR), switcher.onError())
        assertEquals(QualitySwitcher.Decision.Switch(sd, QualitySwitcher.Reason.ERROR), switcher.onError())
        assertEquals(QualitySwitcher.Decision.Switch(low, QualitySwitcher.Reason.ERROR), switcher.onError())
        assertEquals(QualitySwitcher.Decision.GiveUp, switcher.onError())
    }

    /** Versions notées en panne (FHD morte sur Iron TV, 5/12/2026) : jamais de remontée vers elles, baisse en dernier recours. */
    @Test
    fun `broken versions are never an upgrade and the last resort when stepping down`() {
        val hd2 = QualityOption(5, StreamQuality.HD)
        val switcher = QualitySwitcher(listOf(fhd, hd2, hd, sd), initialChannelId = 5, clock = { now }, broken = setOf(1, 2))
        switcher.onReady()
        now += 200_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(50_000_000))

        assertEquals(QualitySwitcher.Decision.Switch(sd, QualitySwitcher.Reason.ERROR), switcher.onError())
        assertEquals(QualitySwitcher.Decision.GiveUp, switcher.onError())

        val alone = QualitySwitcher(listOf(fhd, hd), initialChannelId = 1, clock = { now }, broken = setOf(2))
        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.ERROR), alone.onError())
    }

    /** Écran d'attente du fournisseur en FHD (24/12/2026) : la HD joue, un nouvel essai de la FHD couperait le combat pour rien. */
    @Test
    fun `a version on a waiting screen is not tried again before long`() {
        val switcher = switcher()
        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.ERROR), switcher.onWaitingScreen())
        switcher.onReady()
        repeat(55) {
            now += 60_000
            assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(50_000_000))
        }
        now += 10 * 60_000
        assertEquals(QualitySwitcher.Decision.Switch(fhd, QualitySwitcher.Reason.UPGRADE), switcher.evaluate(50_000_000))
    }

    @Test
    fun `every version on a waiting screen goes back to the first one`() {
        val switcher = switcher(options = listOf(fhd, hd, sd))
        assertEquals(QualitySwitcher.Decision.Stay, switcher.returnTo(1))
        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.ERROR), switcher.onWaitingScreen())
        assertEquals(QualitySwitcher.Decision.Switch(sd, QualitySwitcher.Reason.ERROR), switcher.onWaitingScreen())
        assertEquals(QualitySwitcher.Decision.GiveUp, switcher.onWaitingScreen())
        assertEquals(fhd, (switcher.returnTo(1) as QualitySwitcher.Decision.Switch).option)
        assertEquals(fhd, switcher.current)
        // Rien n'est compté contre les autres : une vraie panne ensuite fait descendre comme d'habitude.
        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.ERROR), switcher.onError())
    }

    private val kingFhd = QualityOption(11, StreamQuality.FHD, provider = 1)
    private val kingHd = QualityOption(12, StreamQuality.HD, provider = 1)
    private val atlasUhd = QualityOption(20, StreamQuality.UHD, provider = 2)
    private val atlasFhd = QualityOption(21, StreamQuality.FHD, provider = 2)
    private val atlasFhd2 = QualityOption(22, StreamQuality.FHD, provider = 2)
    private val atlasHd = QualityOption(23, StreamQuality.HD, provider = 2)
    private val both = listOf(kingFhd, kingHd, atlasUhd, atlasFhd, atlasFhd2, atlasHd)

    private fun QualitySwitcher.next(step: QualitySwitcher.() -> QualitySwitcher.Decision) = (step() as? QualitySwitcher.Decision.Switch)?.option

    /** Playlists réunies (demande de l'utilisateur, 24/12/2026) : la FHD de l'autre fournisseur avant de descendre en HD. */
    @Test
    fun `the same quality at the other provider comes before a lower one`() {
        val switcher = switcher(initial = 11, options = both)
        assertEquals(listOf(atlasFhd, atlasFhd2, kingHd, atlasHd), List(4) { switcher.next { onError() } })
        assertEquals(QualitySwitcher.Decision.GiveUp, switcher.onError())
    }

    /** La version en cours est la dernière de sa qualité dans l'ordre des versions : celle de l'autre, placée avant, est essayée. */
    @Test
    fun `the other provider is tried even when it stands first in the ladder`() {
        val switcher = switcher(initial = 22, options = both)
        assertEquals(kingFhd, switcher.next { onError() })
        assertEquals(atlasFhd, switcher.next { onError() })
        assertEquals(listOf(kingHd, atlasHd), List(2) { switcher.next { onError() } })
    }

    @Test
    fun `a slow provider gives way to the other one at the same quality`() {
        val switcher = switcher(initial = 11, options = both)
        switcher.onReady()
        switcher.onBufferingStarted()
        now += 10_000
        assertEquals(QualitySwitcher.Decision.Switch(atlasFhd, QualitySwitcher.Reason.BUFFERING), switcher.evaluate(null))
    }

    /** Images perdues : l'appareil ne suit pas cette qualité, l'autre fournisseur n'y changerait rien. */
    @Test
    fun `a decoder that cannot follow goes down without changing provider`() {
        val switcher = switcher(initial = 21, options = both)
        switcher.onReady()
        assertEquals(QualitySwitcher.Decision.Switch(atlasHd, QualitySwitcher.Reason.DECODER), switcher.onDroppedFrames(500))
    }

    @Test
    fun `only the other provider is asked for when the quality must not change`() {
        val switcher = switcher(initial = 11, options = both)
        assertEquals(listOf(atlasFhd, null), List(2) { switcher.next { onProviderFailure() } })
        assertEquals(atlasFhd, switcher.current)
        // Rien n'a été compté contre elle : la suite se fait comme d'habitude.
        assertEquals(atlasFhd2, switcher.next { onError() })

        val alone = switcher(options = listOf(fhd, hd))
        assertEquals(QualitySwitcher.Decision.Stay, alone.onProviderFailure())
        assertEquals(fhd, alone.current)
    }

    @Test
    fun `a waiting screen at one provider is looked for at the other first`() {
        val switcher = switcher(initial = 11, options = both)
        assertEquals(atlasFhd, switcher.next { onWaitingScreen(sameQuality = true) })
        assertEquals(QualitySwitcher.Decision.Stay, switcher.onWaitingScreen(sameQuality = true))
        assertEquals(atlasFhd2, switcher.next { onWaitingScreen() })
        // Retour à la première version, celle du départ.
        assertEquals(kingFhd, switcher.next { returnTo(11) })
    }

    @Test
    fun `a version known to be broken elsewhere is not asked for`() {
        val switcher = QualitySwitcher(both, initialChannelId = 11, clock = { now }, broken = setOf(21, 22))
        assertEquals(QualitySwitcher.Decision.Stay, switcher.onProviderFailure())
        assertEquals(listOf(atlasHd, kingHd, null), List(3) { switcher.next { onError() } })
    }

    @Test
    fun `missing versions are skipped`() {
        val switcher = switcher(options = listOf(fhd, low))

        assertEquals(QualitySwitcher.Decision.Switch(low, QualitySwitcher.Reason.ERROR), switcher.onError())
    }

    @Test
    fun `a slow start steps down after the start allowance`() {
        val switcher = switcher()
        switcher.onBufferingStarted()
        now += 11_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))

        now += 1_000
        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.BUFFERING), switcher.evaluate(null))
    }

    @Test
    fun `a long stall during playback steps down`() {
        val switcher = switcher()
        switcher.onBufferingStarted()
        now += 2_000
        switcher.onReady()
        now += 60_000

        switcher.onBufferingStarted()
        // Un petit chargement de quelques secondes se rattrape seul : la qualité reste.
        now += 9_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))
        now += 1_000
        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.BUFFERING), switcher.evaluate(null))
    }

    @Test
    fun `the new version gets the start allowance again`() {
        val switcher = switcher()
        switcher.onReady()
        switcher.onBufferingStarted()
        now += 10_000
        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.BUFFERING), switcher.evaluate(null))

        switcher.onBufferingStarted()
        now += 11_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))
    }

    @Test
    fun `repeated rebuffering steps down`() {
        val switcher = switcher()
        switcher.onReady()
        repeat(2) {
            now += 20_000
            switcher.onBufferingStarted()
            now += 2_000
            switcher.onReady()
            assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))
        }
        now += 20_000
        switcher.onBufferingStarted()
        now += 2_000
        switcher.onReady()

        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.BUFFERING), switcher.evaluate(null))
    }

    @Test
    fun `brief hiccups and spread rebuffers keep the quality`() {
        val switcher = switcher()
        switcher.onReady()
        // Accrocs d'une fraction de seconde, souvent : pas une connexion qui faiblit.
        repeat(20) {
            now += 5_000
            switcher.onBufferingStarted()
            now += 500
            switcher.onReady()
            assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))
        }
        // Vrais chargements, mais espacés de plus d'une minute : la qualité reste aussi.
        repeat(5) {
            now += 70_000
            switcher.onBufferingStarted()
            now += 3_000
            switcher.onReady()
            assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))
        }
    }

    @Test
    fun `reloads asked by the user are not a weak connection`() {
        val switcher = switcher()
        switcher.onReady()
        now += 60_000
        // Pause, retour en arrière, retour au direct : trois rechargements rapprochés, voulus.
        repeat(3) {
            switcher.onUserRestart()
            switcher.onBufferingStarted()
            now += 1_000
            switcher.onReady()
            now += 5_000
        }
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))
        // Retour au direct : le chargement a la tolérance d'un démarrage, pas celle d'un blocage.
        switcher.onUserRestart()
        switcher.onBufferingStarted()
        now += 4_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))
    }

    @Test
    fun `stable playback with enough bandwidth upgrades after the failed version cooled down`() {
        val switcher = switcher()
        switcher.onError() // FHD → HD

        now += 3 * 60_000
        // FHD est encore en délai de grâce (5 min) : pas de remontée.
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(50_000_000))

        now += 3 * 60_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(4_000_000)) // débit insuffisant
        assertEquals(QualitySwitcher.Decision.Switch(fhd, QualitySwitcher.Reason.UPGRADE), switcher.evaluate(20_000_000))
    }

    @Test
    fun `repeated failures lengthen the cooldown`() {
        val switcher = switcher(initial = 2, options = listOf(fhd, hd))
        now = 10 * 60_000
        // Lecture HD stable : remontée en FHD qui échoue deux fois.
        assertEquals(QualitySwitcher.Decision.Switch(fhd, QualitySwitcher.Reason.UPGRADE), switcher.evaluate(50_000_000))
        switcher.onError()
        now += 6 * 60_000
        assertEquals(QualitySwitcher.Decision.Switch(fhd, QualitySwitcher.Reason.UPGRADE), switcher.evaluate(50_000_000))
        switcher.onError()
        now += 6 * 60_000
        // Second échec : délai de 10 min, pas encore écoulé.
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(50_000_000))
    }

    @Test
    fun `stable playback tries the better version even when the bandwidth cannot prove it`() {
        // Direct MPEG-TS : le débit mesuré reste celui de la vidéo en cours (SD).
        val switcher = switcher(initial = 3)
        switcher.onReady()
        now += 60_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(2_500_000))

        now += 30_000
        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.UPGRADE), switcher.evaluate(2_500_000))
        switcher.onReady()
        now += 90_000
        assertEquals(QualitySwitcher.Decision.Switch(fhd, QualitySwitcher.Reason.UPGRADE), switcher.evaluate(5_000_000))
    }

    @Test
    fun `a trial that does not start goes back to the version that worked, then waits longer`() {
        val switcher = switcher(initial = 3)
        switcher.onReady()
        now += 90_000
        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.UPGRADE), switcher.evaluate(null))

        switcher.onBufferingStarted()
        now += 4_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))
        now += 1_000
        assertEquals(QualitySwitcher.Decision.Switch(sd, QualitySwitcher.Reason.BUFFERING), switcher.evaluate(null))

        // HD en délai de grâce (5 min) : pas de nouvel essai avant.
        switcher.onReady()
        now += 3 * 60_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))
        now += 2 * 60_000
        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.UPGRADE), switcher.evaluate(null))
    }

    @Test
    fun `an error during a trial goes back to the version that worked`() {
        val switcher = switcher(initial = 3)
        switcher.onReady()
        now += 90_000
        assertEquals(QualitySwitcher.Decision.Switch(hd, QualitySwitcher.Reason.UPGRADE), switcher.evaluate(null))
        assertEquals(QualitySwitcher.Decision.Switch(sd, QualitySwitcher.Reason.ERROR), switcher.onError())
    }

    @Test
    fun `no trial before the version has played`() {
        val switcher = switcher(initial = 3)
        now += 10 * 60_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))
    }

    @Test
    fun `disabled switching never changes quality`() {
        val switcher = switcher(enabled = false)
        switcher.onBufferingStarted()
        now += 60_000

        assertFalse(switcher.isAdaptive)
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(null))
        assertEquals(QualitySwitcher.Decision.GiveUp, switcher.onError())
    }

    @Test
    fun `single version is not adaptive`() {
        assertFalse(switcher(options = listOf(fhd)).isAdaptive)
        assertTrue(switcher().isAdaptive)
    }

    @Test
    fun `too many dropped frames steps down to a lower quality and never comes back`() {
        val uhd = QualityOption(5, StreamQuality.UHD)
        val uhdBackup = QualityOption(6, StreamQuality.UHD)
        val switcher = switcher(initial = 5, options = listOf(uhd, uhdBackup, fhd))

        assertEquals(QualitySwitcher.Decision.Stay, switcher.onDroppedFrames(60))
        now += 2_000
        // Une autre version 4K poserait le même problème : passage direct en FHD.
        assertEquals(QualitySwitcher.Decision.Switch(fhd, QualitySwitcher.Reason.DECODER), switcher.onDroppedFrames(60))

        now += 600_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(bandwidthBps = 200_000_000))
    }

    @Test
    fun `dropped frames spread over time are tolerated`() {
        val switcher = switcher()
        repeat(5) {
            assertEquals(QualitySwitcher.Decision.Stay, switcher.onDroppedFrames(50))
            now += 10_000
        }
    }

    @Test
    fun `dropped frames do nothing when automatic quality is off`() {
        val switcher = switcher(enabled = false)

        assertEquals(QualitySwitcher.Decision.Stay, switcher.onDroppedFrames(500))
    }

    @Test
    fun `a limit seen on another channel starts below it`() {
        val uhd = QualityOption(5, StreamQuality.UHD)
        val switcher = QualitySwitcher(listOf(uhd, fhd, hd), 5, clock = { now }, decoderCeilingRank = StreamQuality.UHD.rank)

        assertEquals(fhd, switcher.current)
        now += 600_000
        assertEquals(QualitySwitcher.Decision.Stay, switcher.evaluate(bandwidthBps = 200_000_000))
    }

    @Test
    fun `the limit is ignored when automatic quality is off`() {
        val uhd = QualityOption(5, StreamQuality.UHD)
        val switcher = QualitySwitcher(listOf(uhd, fhd), 5, enabled = false, clock = { now }, decoderCeilingRank = StreamQuality.UHD.rank)

        assertEquals(uhd, switcher.current)
    }
}
