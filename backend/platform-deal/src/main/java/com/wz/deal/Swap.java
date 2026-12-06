package com.wz.deal;

import com.wz.ddzz.card.Card;

/**
 * 一次置换：把 targetSeat 的 targetOut 与 donorSeat 的 donorIn 交换。
 * donorSeat = -1 表示从底牌换。记录它是为了复盘与对外验证。
 */
public record Swap(int targetSeat, Card targetOut, int donorSeat, Card donorIn) {
}
