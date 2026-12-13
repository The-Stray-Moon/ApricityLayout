package com.sighs.apricitylayout.wpt;

import java.util.Collections;
import java.util.List;
import java.util.Map;

final class Fixture {
    String id, type, hash, reason;
    Harness harness;

    static final class Harness {
        int status, tests, failed;
    }
    Status status;
    List<Node> nodes = Collections.emptyList();
    List<double[]> rectangles = Collections.emptyList();
    List<Check> checks = Collections.emptyList();

    static final class Node {
        int parent;
        String tag, id;
        Map<String, String> rootBefore;
        boolean middle;
        Map<String, String> style;
        int colSpan = 1, rowSpan = 1;
        double[] intrinsic;
        Text text;
    }

    static final class Text {
        String value, mode;
        double advance, lineHeight, baseline, alignment;
    }

    static final class Check {
        int node;
        int relativeTo = -1;
        String attribute, expected, browser;
    }

    enum Status { PASS, FAIL, UNSUPPORTED, CONVERSION_FAILED, INFRA_ERROR, TIMEOUT }

    static final class Unsupported extends RuntimeException {
        Unsupported(String message) {
            super(message);
        }
    }
}
