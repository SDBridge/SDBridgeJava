package com.housenkui.sdbridgejava;

import java.util.HashMap;

@FunctionalInterface
public interface Callback {
    void call(HashMap<String, Object> map);
}
