package com.sighs.apricitylayout.api.geometry;


public final class LayoutReport {
    private final int computedNodes, reusedNodes, measuredNodes;
    private final boolean cacheHit;

    public LayoutReport(int computedNodes, int reusedNodes, int measuredNodes, boolean cacheHit) {
        this.computedNodes = computedNodes;
        this.reusedNodes = reusedNodes;
        this.measuredNodes = measuredNodes;
        this.cacheHit = cacheHit;
    }

    public int computedNodes() {
        return computedNodes;
    }

    public int reusedNodes() {
        return reusedNodes;
    }

    public int measuredNodes() {
        return measuredNodes;
    }

    public boolean cacheHit() {
        return cacheHit;
    }
}
