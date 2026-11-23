package com.reisarthurdev.karaokez.ytapi;

import java.util.List;

public final class SearchPage {
    public final List<SongItem> items;
    /** Opaco para o app: só é devolvido ao plugin para pedir a próxima página. Null = acabou. */
    public final Object nextPage;

    public SearchPage(List<SongItem> items, Object nextPage) {
        this.items = items;
        this.nextPage = nextPage;
    }
}
