package com.maxsolch.shop.procurement.domain.evidence;

import java.util.List;

/** Text found on a picture by the recognizer that runs on our own server and shares nothing with the AI. */
public record OcrPage(String pageId, List<Word> words) {

    public OcrPage {
        words = List.copyOf(words);
    }

    public record Word(String text, double confidence, Reading.Box box) {
    }

    /** What it proved to read well on our documents; everything else it says is ignored. Off until measured. */
    public record Abilities(boolean numbers, boolean chinese) {
        public static final Abilities NONE = new Abilities(false, false);
    }
}
