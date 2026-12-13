package com.sighs.apricitylayout.api;


/** Stable identity belonging to one tree. Obtain handles from LayoutTree.createNode. */
public abstract class NodeId {
    private final int value;

    protected NodeId(int value) {
        this.value = value;
    }

    public final int value() {
        return value;
    }

    @Override
    public final String toString() {
        return "NodeId(" + value + ")";
    }
}
