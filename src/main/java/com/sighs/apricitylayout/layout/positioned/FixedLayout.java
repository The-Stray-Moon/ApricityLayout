package com.sighs.apricitylayout.layout.positioned;


import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.tree.LayoutNode;

/** Fixed offsets are relative to the owning document's viewport. */
final class FixedLayout {
    private FixedLayout() {}

    static Position offset(LayoutNode element) {
        Size size = Sizing.box(element);
        Layout.ContainingArea viewport = Positioning.viewport(element);
        return AbsoluteLayout.place(element, null, size, viewport.width(), viewport.height(), viewport.x(), viewport.y());
    }
}
