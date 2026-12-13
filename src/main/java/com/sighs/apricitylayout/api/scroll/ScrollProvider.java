package com.sighs.apricitylayout.api.scroll;


public interface ScrollProvider<C> {
    ScrollInfo getScrollInfo(C owner);
}
