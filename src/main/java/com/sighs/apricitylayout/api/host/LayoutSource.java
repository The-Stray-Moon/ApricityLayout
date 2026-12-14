package com.sighs.apricitylayout.api.host;

import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.scroll.ScrollMetrics;

import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.style.LayoutStyle;


import java.util.List;

/**
 * Optional lazy input for hosts which also query geometry before the next full pass.
 */
public interface LayoutSource {
    NodeId parent();

    Object routeIdentity();

    NodeId[] route();

    List<NodeId> children();

    Object childrenIdentity();

    int childCount();

    long nodeVersion();

    List<Object> inlineChildren();

    LayoutStyle style();

    Object styleIdentity();

    LayoutEnvironment<?> environment();

    Size viewport();

    double viewportWidth();

    double viewportHeight();

    String textContent();

    String translatedContent();

    boolean textControl();

    boolean baselineControl();

    boolean centerBaseline();

    boolean lineBreak();

    boolean replaced();

    boolean atomicInline();

    boolean scrollContainer();

    /** A viewport uses the host viewport rather than the root element's used size. */
    default boolean scrollViewport() { return false; }

    /** Intrinsic editable content, excluding the control's padding. */
    default Size controlContent() { return Size.ZERO; }

    /** Discard host geometry whose available dimensions have changed. */
    default void guttersChanged() { sizeInvalidated(); }

    default void publishScrollMetrics(ScrollMetrics metrics) {}

    long layoutVersion();

    long textVersion();

    void publishSize(Size value);

    void sizeInvalidated();

    void publishPosition(Position value);
}
