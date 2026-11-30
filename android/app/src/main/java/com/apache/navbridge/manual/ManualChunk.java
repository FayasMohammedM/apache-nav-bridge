package com.apache.navbridge.manual;

/**
 * One indexed page/section from the 2025 TVS Apache RTR 160 2V Owner's Manual.
 */
public final class ManualChunk {
    public final int page;
    public final String section;
    public final String text;

    public ManualChunk(int page, String section, String text) {
        this.page = page;
        this.section = section;
        this.text = text;
    }
}
