package com.wz.common.crypto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProvableRandomTest {

    @Test
    void seedCommitAndVerify() {
        String seed = ProvableRandom.newServerSeed();
        assertEquals(64, seed.length());
        String commit = ProvableRandom.commit(seed);
        assertEquals(64, commit.length());
        assertTrue(ProvableRandom.verify(seed, commit));
        assertTrue(ProvableRandom.verify(seed, commit.toUpperCase()));
        assertFalse(ProvableRandom.verify(seed, "deadbeef"));
        assertFalse(ProvableRandom.verify(null, commit));
    }

    @Test
    void deriveBytesAndNextIntAreDeterministic() {
        String seed = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        byte[] first = ProvableRandom.deriveBytes(seed, "slot:0:0");
        byte[] second = ProvableRandom.deriveBytes(seed, "slot:0:0");
        byte[] other = ProvableRandom.deriveBytes(seed, "slot:0:1");

        assertArrayEquals(first, second);
        assertFalse(java.util.Arrays.equals(first, other));

        int v1 = ProvableRandom.nextInt(seed, "slot:1:2", 100);
        int v2 = ProvableRandom.nextInt(seed, "slot:1:2", 100);
        assertEquals(v1, v2);
        assertTrue(v1 >= 0 && v1 < 100);
    }
}
