package com.wz.ai.split;

import com.wz.ddzz.play.Play;

import java.util.List;

public record SplitResult(List<Play> plays) {

    public SplitResult {
        plays = List.copyOf(plays);
    }

    public int rounds() {
        return plays.size();
    }
}
