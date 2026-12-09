package com.jjx.engineering.printing.film;

import java.util.Set;

/** 菲林片生命周期真源；申请中的片已有身份，但不具有实物可用性。 */
public final class FilmLifecycleEnums {
    private FilmLifecycleEnums() {}

    public enum CopyStatus {
        REQUESTED,
        AVAILABLE,
        REMAINING,
        EXHAUSTED,
        ARCHIVED,
        DESTROYED,
        CANCELLED;

        public boolean usable() {
            return this == AVAILABLE || this == REMAINING;
        }

        public boolean physical() {
            return this != REQUESTED && this != CANCELLED;
        }
    }

    public enum RequestStatus {
        PENDING,
        PARTIAL,
        DONE,
        CLOSED,
        CANCELLED
    }

    public enum Action {
        REQUEST,
        RECEIVE,
        CANCEL,
        ARCHIVE,
        DESTROY,
        UPDATE_INFO,
        SPLIT,
        SPLIT_IN,
        /** 底片出片单一流程（dev-20261208-165）：出片即实物可用，来源是逐行版本快照。 */
        ISSUE,
        /** 按拼版出片（dev-20261208-160）：已停用入口，历史片仍保留该动作。 */
        ISSUE_BY_IMPOSITION
    }

    public static final Set<String> USABLE =
            Set.of(CopyStatus.AVAILABLE.name(), CopyStatus.REMAINING.name());
}
