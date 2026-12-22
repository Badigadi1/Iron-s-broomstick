package local.broomaddon;

import java.util.List;

enum BroomVariant {
    MAGIC("witch_broom", 1, 1, 1, 1, List.of(
            new Part(0.44, 0.03, 0.47, -1.32, -1.15),
            new Part(0.52, 0.00, 0.51, -1.17, -0.82),
            new Part(0.46, 0.01, 0.49, -0.84, -0.58),
            new Part(0.36, 0.07, 0.43, -0.60, -0.38),
            new Part(0.20, 0.16, 0.35, -0.39, 0.02),
            new Part(0.20, 0.16, 0.35, 0.01, 0.37),
            new Part(0.20, 0.16, 0.46, 0.35, 0.67),
            new Part(0.20, 0.30, 0.48, 0.64, 1.15))),
    FIRE("fire_broom", 1.35, 1.15, 1.10F, 1.20, List.of(
            new Part(0.62, 0.00, 0.52, -1.32, -1.11),
            new Part(0.54, 0.01, 0.53, -1.13, -0.86),
            new Part(0.43, 0.04, 0.54, -0.88, -0.60),
            new Part(0.35, 0.07, 0.43, -0.62, -0.37),
            new Part(0.20, 0.16, 0.35, -0.39, 0.37),
            new Part(0.20, 0.16, 0.47, 0.35, 0.66),
            new Part(0.20, 0.30, 0.48, 0.64, 0.97),
            new Part(0.20, 0.30, 0.63, 0.95, 1.15))),
    BLOOD("blood_broom", 1.15, 1.25, 1.50F, 1.20, List.of(
            // The blade curves forward at both ends.
            new Part(0.14, 0.92, 1.26, -1.34, -1.02),
            new Part(0.29, 0.33, 0.96, -1.41, -1.04),
            new Part(0.14, 0.00, 0.40, -1.26, -0.72),
            new Part(0.24, 0.73, 0.94, -1.12, -0.71),
            new Part(0.18, 0.55, 0.91, -0.75, -0.33),
            new Part(0.31, 0.36, 0.79, -0.36, 0.01),
            new Part(0.19, 0.36, 0.60, -0.02, 0.62),
            new Part(0.41, 0.40, 0.79, 0.59, 1.03))),
    NATURE("nature_broom", 1.20, 1.30, 1.35F, 1.15, List.of(
            new Part(0.56, 0.01, 0.49, -1.25, -1.10),
            new Part(0.63, 0.00, 0.52, -1.12, -0.78),
            new Part(0.55, 0.02, 0.49, -0.80, -0.53),
            new Part(0.40, 0.07, 0.45, -0.55, -0.36),
            new Part(0.26, 0.09, 0.40, -0.38, 0.36),
            new Part(0.35, 0.13, 0.38, 0.34, 0.80),
            new Part(0.52, 0.13, 0.63, 0.78, 1.12),
            new Part(0.39, 0.13, 0.55, 1.10, 1.25))),
    ICE("ice_broom", 1.10, 1.35, 1.25F, 1.30, List.of(
            new Part(0.62, 0.00, 0.72, -1.41, -1.11),
            new Part(0.62, 0.04, 0.73, -1.14, -0.83),
            new Part(0.44, 0.07, 0.58, -0.85, -0.60),
            new Part(0.30, 0.20, 0.54, -0.62, -0.35),
            new Part(0.26, 0.21, 0.48, -0.37, 0.35),
            new Part(0.14, 0.31, 0.56, 0.33, 0.71),
            new Part(0.26, 0.14, 0.64, 0.69, 0.92),
            new Part(0.26, 0.14, 0.64, 0.90, 1.08))),
    LIGHTNING("lightning_broom", 1.30, 1.55, 1.15F, 1.05, List.of(
            new Part(0.36, 0.16, 0.53, -1.22, -1.11),
            new Part(0.66, 0.01, 0.69, -1.14, -0.83),
            new Part(0.68, 0.01, 0.69, -0.85, -0.60),
            new Part(0.60, -0.01, 0.56, -0.62, -0.35),
            new Part(0.40, 0.00, 0.50, -0.37, 0.35),
            new Part(0.14, 0.31, 0.52, 0.33, 0.71),
            new Part(0.18, 0.27, 0.66, 0.69, 0.92),
            new Part(0.26, 0.18, 0.69, 0.90, 1.23))),
    HOLY("holy_broom", 1.20, 1.15, 1.20F, 1.50, List.of(
            new Part(0.86, 0.14, 0.57, -1.31, -1.11),
            new Part(1.52, -0.10, 0.68, -1.14, -0.83),
            new Part(1.42, -0.07, 0.65, -0.85, -0.60),
            new Part(1.12, -0.01, 0.55, -0.62, -0.35),
            new Part(0.14, 0.20, 0.33, -0.37, 0.35),
            new Part(0.16, 0.19, 0.35, 0.33, 0.71),
            new Part(0.18, 0.19, 0.35, 0.69, 0.92),
            new Part(0.20, 0.22, 0.32, 0.90, 1.15))),
    EVOCATION("evocation_broom", 1.25, 1.25, 1.25F, 1.25, List.of(
            new Part(0.96, -0.01, 0.93, -1.58, -1.11),
            new Part(0.96, 0.25, 0.93, -1.14, -0.83),
            new Part(0.94, 0.25, 0.93, -0.85, -0.60),
            new Part(0.96, 0.25, 0.93, -0.62, -0.35),
            new Part(0.16, 0.27, 0.48, -0.37, 0.35),
            new Part(0.14, 0.33, 0.58, 0.33, 0.71),
            new Part(0.30, 0.02, 0.58, 0.69, 0.92),
            new Part(0.32, -0.01, 0.59, 0.90, 1.19)));

    static final int PART_COUNT = 8;

    final String id;
    final double maxSpeed;
    final double acceleration;
    final float turnPerTick;
    final double ascent;
    final double descent;
    final List<Part> parts;

    BroomVariant(String id, double speed, double acceleration, float turn, double vertical, List<Part> parts) {
        if (parts.size() != PART_COUNT) {
            throw new IllegalArgumentException("Expected " + PART_COUNT + " parts for " + id);
        }
        this.id = id;
        this.maxSpeed = 0.61732 * speed;
        this.acceleration = 0.0209 * acceleration;
        this.turnPerTick = 5.75F * turn;
        this.ascent = 0.272 * vertical;
        this.descent = ascent;
        this.parts = parts;
    }

    double seatHeight() {
        return switch (this) {
            case BLOOD -> 0.592;
            case ICE -> 0.455359;
            case LIGHTNING -> 0.484;
            case EVOCATION -> 0.459;
            default -> 0.364;
        };
    }

    record Part(double width, double bottom, double top, double back, double front) {}
}
