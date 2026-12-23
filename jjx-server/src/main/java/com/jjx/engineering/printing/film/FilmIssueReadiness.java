package com.jjx.engineering.printing.film;

/** 出片申请底片齐备情况：只读派生，不改变底片或申请单生命周期。 */
public enum FilmIssueReadiness {
    READY, PARTIAL, NONE, NO_STYLES;

    public enum Filter {
        ALL, MISSING,
        /** 兼容旧调用方的“无可用底片”过滤，不用于新版缺片筛选。 */
        UNISSUED
    }

    public static FilmIssueReadiness fromCoverage(int styleCount, int coveredStyleCount) {
        if (styleCount <= 0) return NO_STYLES;
        if (coveredStyleCount <= 0) return NONE;
        return coveredStyleCount < styleCount ? PARTIAL : READY;
    }
}
