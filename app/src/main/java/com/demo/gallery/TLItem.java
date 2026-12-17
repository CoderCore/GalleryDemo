package com.demo.gallery;

/** 时间线条目：年份头 / 月份头 / 日期头 / 照片 */
public final class TLItem {
    public static final int TYPE_YEAR = 0;
    public static final int TYPE_MONTH = 1;
    public static final int TYPE_DAY = 2;
    public static final int TYPE_PHOTO = 3;

    public final int type;
    public String text;      // 主文本
    public String subText;   // 副文本（日期头的小字）
    public PhotoInfo photo;  // type==PHOTO 时有效

    private TLItem(int type) { this.type = type; }

    public static TLItem year(String text) {
        TLItem it = new TLItem(TYPE_YEAR); it.text = text; return it;
    }

    public static TLItem month(String text) {
        TLItem it = new TLItem(TYPE_MONTH); it.text = text; return it;
    }

    public static TLItem day(String num, String sub) {
        TLItem it = new TLItem(TYPE_DAY); it.text = num; it.subText = sub; return it;
    }

    public static TLItem photo(PhotoInfo p) {
        TLItem it = new TLItem(TYPE_PHOTO); it.photo = p; return it;
    }

    public boolean isHeader() { return type != TYPE_PHOTO; }
}
