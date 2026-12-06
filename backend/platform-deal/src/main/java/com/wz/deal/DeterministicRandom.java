package com.wz.deal;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 确定性随机源：SHA-256 计数器模式。给定同一个种子，序列完全可复现，
 * 且种子是密码学随机时不可预测，避免用普通 PRNG 导致牌序被推算。
 */
public final class DeterministicRandom {

    private static final int BLOCK_SIZE = 32;

    private final byte[] seed;
    private final byte[] block = new byte[BLOCK_SIZE];
    private final MessageDigest digest;
    private long counter;
    private int offset = BLOCK_SIZE;

    public DeterministicRandom(byte[] seed) {
        this.seed = seed.clone();
        try {
            this.digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound 必须大于 0");
        }
        int bits;
        int value;
        do {
            bits = nextInt32() >>> 1;
            value = bits % bound;
        } while (bits - value + (bound - 1) < 0);
        return value;
    }

    private int nextInt32() {
        if (offset + 4 > BLOCK_SIZE) {
            refill();
        }
        int value = ((block[offset] & 0xFF) << 24)
                | ((block[offset + 1] & 0xFF) << 16)
                | ((block[offset + 2] & 0xFF) << 8)
                | (block[offset + 3] & 0xFF);
        offset += 4;
        return value;
    }

    private void refill() {
        digest.reset();
        digest.update(seed);
        digest.update(ByteBuffer.allocate(Long.BYTES).putLong(counter++).array());
        byte[] out = digest.digest();
        System.arraycopy(out, 0, block, 0, BLOCK_SIZE);
        offset = 0;
    }
}
