package com.sighs.apricitylayout.api.content;


public interface InlineContentProvider<C> {
    InlineContent getInlineContent(C owner);
}
