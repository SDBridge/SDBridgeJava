package com.housenkui.sdbridgejava;

@FunctionalInterface
public interface ConsolePipe {
    void post(String level, String message);
}
