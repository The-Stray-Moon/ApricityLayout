package com.sighs.apricitylayout.api.measure;


public interface MeasureCallback<C> {
    MeasureResult measure(C owner, MeasureInput input);
}
