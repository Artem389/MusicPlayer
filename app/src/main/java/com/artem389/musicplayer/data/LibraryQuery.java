package com.artem389.musicplayer.data;

public class LibraryQuery {
    public int category = Track.CATEGORY_MUSIC;
    public boolean favoritesOnly;
    public String author = "";
    public int dateField;
    public long dateFrom;
    public long dateTo = Long.MAX_VALUE;
    public int sortMode;
    public String search = "";

    public LibraryQuery copy() {
        LibraryQuery copy = new LibraryQuery();
        copy.category = category;
        copy.favoritesOnly = favoritesOnly;
        copy.author = author;
        copy.dateField = dateField;
        copy.dateFrom = dateFrom;
        copy.dateTo = dateTo;
        copy.sortMode = sortMode;
        copy.search = search;
        return copy;
    }
}
