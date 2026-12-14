package com.sighs.apricitylayout.api.style;


public enum Overflow {VISIBLE, HIDDEN, CLIP, SCROLL, AUTO;

    public boolean scrollable() {
        return this == AUTO || this == SCROLL || this == HIDDEN;
    }

    public Overflow pairedWith(Overflow other) {
        if (!other.scrollable()) return this;
        return this == VISIBLE ? AUTO : this == CLIP ? HIDDEN : this;
    }
}
