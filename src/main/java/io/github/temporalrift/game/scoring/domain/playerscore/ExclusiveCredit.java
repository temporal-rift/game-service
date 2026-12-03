package io.github.temporalrift.game.scoring.domain.playerscore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Exclusive credit groups over one seat's reasons of one era. In each group only the first listed reason that occurs
 * is credited, once; every other occurrence of a grouped reason is suppressed by it, including a repeat of the
 * credited reason itself. Reasons outside every group are always credited.
 */
public final class ExclusiveCredit {

    private ExclusiveCredit() {}

    /**
     * @param reasons one seat's reasons of one era, in their scoring order
     * @param groups each group's reasons in priority order
     * @return per position of {@code reasons}, the credited reason that suppresses it, or {@code null} when it is
     *     credited
     */
    public static List<ScoreReason> suppressions(List<ScoreReason> reasons, List<List<ScoreReason>> groups) {
        Objects.requireNonNull(reasons, "reasons must not be null");
        Objects.requireNonNull(groups, "groups must not be null");
        var suppressedBy = new ScoreReason[reasons.size()];
        for (var group : groups) {
            var credited = group.stream().filter(reasons::contains).findFirst();
            if (credited.isEmpty()) {
                continue;
            }
            boolean creditGiven = false;
            for (int index = 0; index < reasons.size(); index++) {
                var reason = reasons.get(index);
                if (!group.contains(reason)) {
                    continue;
                }
                if (reason == credited.get() && !creditGiven) {
                    creditGiven = true;
                } else {
                    suppressedBy[index] = credited.get();
                }
            }
        }
        return new ArrayList<>(Arrays.asList(suppressedBy));
    }
}
