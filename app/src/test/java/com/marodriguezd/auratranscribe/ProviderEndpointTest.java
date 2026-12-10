package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ProviderEndpointTest {

    @Test
    public void chatCompletionsIsAppendedToTheBaseUrl() {
        assertEquals("https://api.example.com/v1/chat/completions",
                ProviderEndpoint.chatCompletions("https://api.example.com/v1"));
    }

    @Test
    public void surroundingWhitespaceIsIgnored() {
        assertEquals("https://api.example.com/v1/chat/completions",
                ProviderEndpoint.chatCompletions("  https://api.example.com/v1  "));
    }

    @Test
    public void trailingSlashesAreCollapsed() {
        assertEquals("https://api.example.com/v1/chat/completions",
                ProviderEndpoint.chatCompletions("https://api.example.com/v1///"));
    }

    @Test
    public void anAlreadyResolvedChatEndpointIsKept() {
        assertEquals("https://api.example.com/v1/chat/completions",
                ProviderEndpoint.chatCompletions("https://api.example.com/v1/chat/completions"));
    }

    @Test
    public void aMissingBaseUrlStillResolvesTheChatPath() {
        assertEquals("/chat/completions", ProviderEndpoint.chatCompletions(null));
        assertEquals("/chat/completions", ProviderEndpoint.chatCompletions(""));
        assertEquals("/chat/completions", ProviderEndpoint.chatCompletions("   "));
    }

    @Test
    public void modelsIsAppendedToTheBaseUrl() {
        assertEquals("https://api.example.com/v1/models",
                ProviderEndpoint.models("https://api.example.com/v1"));
    }

    @Test
    public void modelsIgnoresSurroundingWhitespaceAndTrailingSlashes() {
        assertEquals("https://api.example.com/v1/models",
                ProviderEndpoint.models(" https://api.example.com/v1// "));
    }

    @Test
    public void anAlreadyResolvedModelsEndpointIsKept() {
        assertEquals("https://api.example.com/v1/models",
                ProviderEndpoint.models("https://api.example.com/v1/models"));
    }

    @Test
    public void aMissingBaseUrlStillResolvesTheModelsPath() {
        assertEquals("/models", ProviderEndpoint.models(null));
        assertEquals("/models", ProviderEndpoint.models(""));
    }

    @Test
    public void geminiPresetEndpointsResolveUnderTheOpenAiCompatibleBase() {
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
                ProviderEndpoint.chatCompletions(
                        "https://generativelanguage.googleapis.com/v1beta/openai/"));
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai/models",
                ProviderEndpoint.models(
                        "https://generativelanguage.googleapis.com/v1beta/openai/"));
    }

    @Test
    public void anthropicPresetEndpointsResolveUnderTheV1Base() {
        assertEquals("https://api.anthropic.com/v1/chat/completions",
                ProviderEndpoint.chatCompletions("https://api.anthropic.com/v1/"));
        assertEquals("https://api.anthropic.com/v1/models",
                ProviderEndpoint.models("https://api.anthropic.com/v1/"));
    }

    @Test
    public void deepSeekPresetEndpointsResolveUnderTheV1Base() {
        assertEquals("https://api.deepseek.com/v1/chat/completions",
                ProviderEndpoint.chatCompletions("https://api.deepseek.com/v1"));
        assertEquals("https://api.deepseek.com/v1/models",
                ProviderEndpoint.models("https://api.deepseek.com/v1"));
    }

    @Test
    public void aBaseUrlThatEndsWithTheOtherPathIsNotConfused() {
        assertEquals("https://api.example.com/v1/models/chat/completions",
                ProviderEndpoint.chatCompletions("https://api.example.com/v1/models"));
    }
}
