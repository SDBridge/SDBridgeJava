package com.housenkui.sdbridgejava;

import java.util.HashMap;

@FunctionalInterface
public interface Handler {
    void handler(HashMap<String, Object> map, Callback callback);
}
