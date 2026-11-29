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
     * Compact MiniMessage lines for the errand scoreboard, only what is needed: the name, the short goal, the progress
     * with a bar (only when there is something to count), the stage (only for a chain of several stages) and the time
     * limit (only when there is one). Labels start with a capital; the symbols exist in the default Minecraft font.
     */
    public static List<String> lines(Objective objective, int others) {
        if (objective == null) return List.of();
        List<String> lines = new ArrayList<>();
        lines.add("<gold>\u2726 Поручение");
        lines.add("<white>" + oneLine(objective.name(), 24));
        String goal = objective.task();
        if (goal != null && !goal.isBlank()) {
            blank(lines);
            lines.add("<green>\u27a4 Цель");
            for (String part : wrap(goal, 28, 2)) lines.add("<gray>" + part);
        }
        if (objective.required() > 1) {
            blank(lines);
            lines.add("<green>\u2714 Сделано <white>" + objective.progress() + "<dark_gray>/<white>" + objective.required());
            lines.add(miniBar(objective.progress(), objective.required()));
        }
        if (objective.steps() > 1) {
            blank(lines);
            lines.add("<aqua>\u2691 Этап <white>" + objective.step() + "<dark_gray>/<white>" + objective.steps());
        }
        if (objective.timeLeft() != null && !objective.timeLeft().isBlank()) {
            if (objective.steps() <= 1) blank(lines);
            lines.add("<yellow>\u231b Осталось <white>" + objective.timeLeft());
        }
        if (others > 0) {
            blank(lines);
            lines.add("<dark_gray>+ ещё поручений: " + others);
        }
        return List.copyOf(lines.subList(0, Math.min(15, lines.size())));
    }

    /** An empty line between sections; each has its own width so the board keeps them as separate lines. */
    private static void blank(List<String> lines) {
        lines.add(" ".repeat(1 + (int) lines.stream().filter(String::isBlank).count()));
    }

    /** A bar in brackets, 20 solid cells: green for done, dark for the rest. */
    private static String miniBar(int progress, int required) {
        int cells = 20;
        int filled = required <= 0 ? 0 : Math.min(cells, Math.max(0, (int) ((long) progress * cells / required)));
        return "<dark_gray>[<green>" + "\u2588".repeat(filled) + "<dark_gray>" + "\u2588".repeat(cells - filled) + "]";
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
