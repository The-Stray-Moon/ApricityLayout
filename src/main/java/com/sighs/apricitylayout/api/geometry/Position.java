package com.sighs.apricitylayout.api.geometry;


public final class Position {
    public static final Position ZERO = new Position(0, 0);

    public final double x;
    public final double y;

    public Position(double x, double y) {
        this.x = x;
        this.y = y;
    }

    public Position add(Position position) {
        return new Position(x + position.x, y + position.y);
    }

    @Override
    public String toString() {
        return "[" + x + "," + y + "]";
    }
}
