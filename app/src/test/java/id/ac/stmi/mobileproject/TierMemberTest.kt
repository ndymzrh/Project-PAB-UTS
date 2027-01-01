package id.ac.stmi.mobileproject

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TierMemberTest {
    @Test fun batasTingkat() {
        assertEquals(TierMember.BARU, TierMember.untuk(0))
        assertEquals(TierMember.BARU, TierMember.untuk(4))
        assertEquals(TierMember.LOYAL, TierMember.untuk(5))
        assertEquals(TierMember.LOYAL, TierMember.untuk(14))
        assertEquals(TierMember.PRIORITAS, TierMember.untuk(15))
        assertEquals(TierMember.PRIORITAS, TierMember.untuk(100))
    }

    @Test fun tingkatBerikutnya() {
        assertEquals(TierMember.LOYAL, TierMember.BARU.berikutnya)
        assertEquals(TierMember.PRIORITAS, TierMember.LOYAL.berikutnya)
        assertNull(TierMember.PRIORITAS.berikutnya)
    }
}
