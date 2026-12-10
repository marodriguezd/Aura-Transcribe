package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SourceLanguageResolverTest {

    private static String detect(String text) {
        return SourceLanguageResolver.detectFromText(text);
    }

    private static String withLexicon(String text) {
        return SourceLanguageResolver.detectFromTextWithLexicon(text);
    }

    @Test
    public void detectsNonLatinScripts() {
        assertEquals("zh", detect("今天我们学习中文。"));
        assertEquals("zh", detect("Red Note 的评论区"));
        assertEquals("ja", detect("今日は日本語を勉強します。"));
        assertEquals("ko", detect("오늘은 한국어를 공부합니다."));
        assertEquals("ru", detect("Сегодня мы учим русский язык."));
    }

    @Test
    public void distinctiveMarkersDecideLatinLanguages() {
        assertEquals("es", detect("mañana niño"));
        assertEquals("es", detect("¿Qué tal estás?"));
        assertEquals("de", detect("Straße Fußball"));
        assertEquals("de", detect("über morgen Mädchen grüße"));
        assertEquals("fr", detect("L'être est dans la forêt"));
        assertEquals("it", detect("più o meno"));
        assertEquals("pt", detect("não são pão coração"));
    }

    @Test
    public void uppercaseMarkersDecideTheSameLanguages() {
        assertEquals("de", detect("ÜBER ÄRGERT ÖFTER"));
        assertEquals("fr", detect("FORÊT FRANÇAISE"));
        assertEquals("it", detect("PIÙ O MENO CITTÀ CÒSÌ"));
        assertEquals("pt", detect("CORAÇÃO NÃO SÃO"));
        assertEquals("es", detect("MAÑANA NIÑO"));
    }

    @Test
    public void ambiguousOrEmptyTextIsUnresolved() {
        assertNull(detect("this is plain english text"));
        assertNull(detect("café"));
        assertNull(detect(""));
        assertNull(detect(null));
        assertNull(detect("…"));
    }

    @Test
    public void aFixedModelLanguageWinsOverDetection() {
        assertEquals("es", SourceLanguageResolver.resolve("今天我们学习中文。", "es-ES"));
        assertEquals("zh", SourceLanguageResolver.resolve("今天我们学习中文。", "auto"));
        assertEquals("zh", SourceLanguageResolver.resolve("今天我们学习中文。", ""));
        assertEquals("zh", SourceLanguageResolver.resolve("今天我们学习中文。", null));
        assertEquals("zh", SourceLanguageResolver.resolve("今天我们学习中文。", "xx-XX"));
        assertNull(SourceLanguageResolver.resolve("this is plain english text", "auto"));
    }

    @Test
    public void primaryCodeOnlyReturnsSupportedLanguages() {
        assertEquals("en", SourceLanguageResolver.primaryCode("en-US"));
        assertEquals("es", SourceLanguageResolver.primaryCode("es-ES"));
        assertEquals("zh", SourceLanguageResolver.primaryCode("zh-CN"));
        assertEquals("pt", SourceLanguageResolver.primaryCode("pt-PT"));
        assertNull(SourceLanguageResolver.primaryCode("auto"));
        assertNull(SourceLanguageResolver.primaryCode(""));
        assertNull(SourceLanguageResolver.primaryCode(null));
        assertNull(SourceLanguageResolver.primaryCode("  "));
        assertNull(SourceLanguageResolver.primaryCode("xx-XX"));
    }

    @Test
    public void extendedResolutionPrefersSourceThenModelThenTextThenMemory() {
        assertEquals("es", SourceLanguageResolver.resolve("hello world", "es-ES", "en-US", null));
        assertEquals("en", SourceLanguageResolver.resolve("hello world", "auto", "en-US", null));
        assertEquals("fr", SourceLanguageResolver.resolve("ok", "auto", "auto", "fr"));
        assertNull(SourceLanguageResolver.resolve("...", "auto", "auto", "fr"));
    }

    @Test
    public void theLexiconDetectsTheSixLatinLanguages() {
        assertEquals("en", withLexicon("Hello everyone, welcome back to the channel"));
        assertEquals("es", withLexicon("Hola a todos y bienvenidos a este video de hoy"));
        assertEquals("fr", withLexicon("bonjour les amis dans cette ville"));
        assertEquals("de", withLexicon("hallo und willkommen in dieser welt heute"));
        assertEquals("it", withLexicon("ciao sono molto contento oggi"));
        assertEquals("pt", withLexicon("ola muito obrigado por isso hoje"));
    }

    @Test
    public void theLexiconRejectsShortAmbiguousInput() {
        assertNull(withLexicon("cafe"));
        assertNull(withLexicon("hotel"));
        assertNull(withLexicon("test"));
        assertNull(withLexicon("OK"));
        assertNull(withLexicon("12345"));
        assertNull(withLexicon("..."));
    }

    @Test
    public void hasLetterOrDigitIgnoresPunctuation() {
        assertTrue(SourceLanguageResolver.hasLetterOrDigit("abc"));
        assertTrue(SourceLanguageResolver.hasLetterOrDigit("123"));
        assertTrue(SourceLanguageResolver.hasLetterOrDigit("123a"));
        assertFalse(SourceLanguageResolver.hasLetterOrDigit("..."));
        assertFalse(SourceLanguageResolver.hasLetterOrDigit(null));
    }
}
