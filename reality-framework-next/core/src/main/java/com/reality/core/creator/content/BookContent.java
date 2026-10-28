package com.reality.core.creator.content;

import java.util.List;
import java.nio.charset.StandardCharsets;

/** Plain text only. A player's edits belong to their original item, never the template. */
public record BookContent(List<String> pages,boolean editable) {
    public static final int MAX_PAGES=100,MAX_PAGE_LENGTH=1024;
    // Keep both open/save packets below the 32 KiB serverbound payload limit.
    public static final int MAX_BYTES=30000;
    public BookContent {
        pages=List.copyOf(pages);
        if(pages.isEmpty()||pages.size()>MAX_PAGES||pages.stream().anyMatch(p->p.length()>MAX_PAGE_LENGTH))
            throw new IllegalArgumentException("书籍需要 1–100 页，每页最多 1024 字符");
        if(pages.stream().mapToInt(p->p.getBytes(StandardCharsets.UTF_8).length).sum()>MAX_BYTES)
            throw new IllegalArgumentException("书籍正文总量超过 30000 UTF-8 字节，请缩短正文或拆成多本书");
    }
}
