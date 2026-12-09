package com.jjx.engineering.printing.film;

import java.util.Set;

/** 菲林片生命周期真源；申请中的片已有身份，但不具有实物可用性。 */
public final class FilmLifecycleEnums {
    private FilmLifecycleEnums() {}

    public enum CopyStatus {
        /** 已提交出片申请：片身份与冻结内容已建，实物尚未做出来（待出片）。 */
        REQUESTED,
        /** 出片已登记（片子已做出来），等待回片登记（待回片）。 */
        ISSUED,
        AVAILABLE,
        REMAINING,
        EXHAUSTED,
        ARCHIVED,
        DESTROYED,
        CANCELLED;

        /** 可用 = 已回片登记；待出片/待回片都不得用于晒版与齐套。 */
        public boolean usable() {
            return this == AVAILABLE || this == REMAINING;
        }

        /** 实物层：登记出片后才有实物；待出片与已取消不算实物。 */
        public boolean physical() {
            return this != REQUESTED && this != CANCELLED;
        }

        /** 待回片：出片已登记、回片登记前不可用。 */
        public boolean awaitingReceipt() {
            return this == ISSUED;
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
        /** 出片登记（dev-20261209-013）：纯登记动作，登记后片从待出片转待回片。 */
        ISSUE,
        /** 按拼版出片（dev-20261208-160）：已停用入口，历史片仍保留该动作。 */
        ISSUE_BY_IMPOSITION
    }

    public static final Set<String> USABLE =
            Set.of(CopyStatus.AVAILABLE.name(), CopyStatus.REMAINING.name());
}
