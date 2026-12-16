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
    FIRE("fire_broom", 1.30, 1.20, 1.20F, 1.15, List.of(
            new Part(0.62, 0.00, 0.52, -1.32, -1.11),
            new Part(0.54, 0.01, 0.53, -1.13, -0.86),
            new Part(0.43, 0.04, 0.54, -0.88, -0.60),
            new Part(0.35, 0.07, 0.43, -0.62, -0.37),
            new Part(0.20, 0.16, 0.35, -0.39, 0.37),
            new Part(0.20, 0.16, 0.47, 0.35, 0.66),
            new Part(0.20, 0.30, 0.48, 0.64, 0.97),
            new Part(0.20, 0.30, 0.63, 0.95, 1.15)));

    static final int PART_COUNT = 8;
    static final double SEAT_HEIGHT = 0.364;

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
        this.descent = 0.152 * vertical;
        this.parts = parts;
    }

    record Part(double width, double bottom, double top, double back, double front) {}
}
