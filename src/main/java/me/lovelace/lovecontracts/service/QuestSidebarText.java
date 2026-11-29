package me.lovelace.lovecontracts.service;

import me.lovelace.lovecontracts.util.LoreBar;

import java.util.*;

public final class QuestSidebarText {
    public record Objective(
            String id,
            String name,
            String task,
            int step,
            int steps,
            int progress,
            int required,
            String timeLeft,
            String rewardText
    ) {}

    private QuestSidebarText() {}

    public static Objective select(List<Objective> objectives, String focus) {
        return objectives.stream().filter(o -> o.id().equals(focus)).findFirst()
                .orElse(objectives.isEmpty() ? null : objectives.getFirst());
    }

    /**
     * Compact MiniMessage lines for the errand scoreboard, in the server's common board style: a grey label, a
     * green arrow, a white value ("поручение ▸ Помощь деревне"). A stage is shown only for a chain of several stages,
     * a bar only when there is something to count.
     */
    public static List<String> lines(Objective objective, int others) {
        if (objective == null) return List.of();
        List<String> lines = new ArrayList<>();
        lines.add("<gray>поручение <green>\u25b8 <gold>" + oneLine(objective.name(), 22));
        if (objective.steps() > 1) {
            lines.add("<gray>этап <green>\u25b8 <white>" + objective.step() + "<dark_gray>/<white>" + objective.steps());
        }
        String goal = objective.task();
        if (goal != null && !goal.isBlank()) {
            List<String> wrapped = wrap(goal, 28, 2);
            lines.add("<gray>цель <green>\u25b8");
            for (String part : wrapped) lines.add("<white> " + part);
        }
        if (objective.required() > 1) {
            lines.add("<gray>сделано <green>\u25b8 <white>" + objective.progress() + "<dark_gray>/<white>" + objective.required());
            lines.add(miniBar(objective.progress(), objective.required()));
        }
        if (objective.timeLeft() != null && !objective.timeLeft().isBlank()) {
            lines.add("<gray>осталось <yellow>\u25b8 <white>" + objective.timeLeft());
        }
        if (objective.rewardText() != null && !objective.rewardText().isBlank()) {
            lines.add("<gray>награда <gold>\u25b8 <white>" + objective.rewardText());
        }
        if (others > 0) {
            lines.add("<dark_gray>ещё поручений \u25b8 <gray>" + others);
        }
        return List.copyOf(lines.subList(0, Math.min(15, lines.size())));
    }

    /** Ten thin cells: green for done, dark for the rest; a full bar only at the full amount. */
    private static String miniBar(int progress, int required) {
        int cells = 10;
        int filled = required <= 0 ? 0 : Math.min(cells, Math.max(0, (int) ((long) progress * cells / required)));
        return "<green>" + "\u258c".repeat(filled) + "<dark_gray>" + "\u258c".repeat(cells - filled);
    }

    private static String oneLine(String text, int limit) {
        if (text == null) return "";
        String t = text.replaceAll("\\s+", " ").trim();
        return t.codePointCount(0, t.length()) <= limit ? t : t.substring(0, t.offsetByCodePoints(0, limit - 1)) + "\u2026";
    }

    private static List<String> wrap(String text, int width, int maxLines) {
        List<String> out = new ArrayList<>();
        String remaining = text.replaceAll("\\s+", " ").trim();
        while (!remaining.isEmpty() && out.size() < maxLines) {
            if (remaining.length() <= width) { out.add(remaining); remaining = ""; break; }
            int cut = remaining.lastIndexOf(' ', width);
            if (cut < 8) cut = width;
            out.add(remaining.substring(0, cut));
            remaining = remaining.substring(cut).stripLeading();
        }
        if (!remaining.isEmpty()) {
            String last = out.remove(out.size() - 1);
            out.add(last.length() > width - 1 ? last.substring(0, width - 1) + "\u2026" : last + "\u2026");
        }
        return out;
    }
}
