package lab.tvmedia;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class AiTextTest {

    @Test
    public void quotesAndEscapesJsonStrings() {
        assertEquals("\"plain\"", AiText.quote("plain"));
        assertEquals("\"a\\\"b\\nc\\\\d\"", AiText.quote("a\"b\nc\\d"));
        assertEquals("\"\"", AiText.quote(null));
    }

    @Test
    public void buildsOpenAiCompatibleRequestWithImages() {
        String request = AiText.buildChatRequest("MiniCPM-V46", "pick \"best\"",
                Arrays.asList("QUJD", "REVG"));
        assertTrue(request.startsWith("{\"model\":\"MiniCPM-V46\""));
        assertTrue(request.contains("\"role\":\"user\""));
        assertTrue(request.contains("{\"type\":\"text\",\"text\":\"pick \\\"best\\\"\"}"));
        assertTrue(request.contains("data:image/jpeg;base64,QUJD"));
        assertTrue(request.contains("data:image/jpeg;base64,REVG"));
    }

    @Test
    public void buildRequestWithoutImagesIsTextOnly() {
        String request = AiText.buildChatRequest("m", "p", Collections.emptyList());
        assertTrue(request.contains("\"type\":\"text\""));
        assertTrue(!request.contains("image_url"));
    }

    @Test
    public void extractsJsonFromCodeFenceAndNoise() {
        assertEquals("{\"title\":\"a\"}", AiText.extractJson("```json\n{\"title\":\"a\"}\n```"));
        assertEquals("{\"title\":\"a\"}", AiText.extractJson("好的：{\"title\":\"a\"} 完成"));
        assertNull(AiText.extractJson("no json here"));
        assertNull(AiText.extractJson(null));
    }

    @Test
    public void parsesPlanWithChineseContent() {
        AiText.Plan plan = AiText.parsePlan(
                "```json\n{\"title\":\"夏日回忆\",\"picks\":[2, 0, 4],\"captions\":[\"海边日落\",\"山顶云海\",\"街角咖啡\"]}\n```");
        assertNotNull(plan);
        assertEquals("夏日回忆", plan.title);
        assertEquals(Arrays.asList(2, 0, 4), plan.picks);
        assertEquals(Arrays.asList("海边日落", "山顶云海", "街角咖啡"), plan.captions);
    }

    @Test
    public void parsesEscapedStringsAndUnicode() {
        AiText.Plan plan = AiText.parsePlan(
                "{\"title\":\"a\\u0041b\",\"picks\":[1],\"captions\":[\"他说\\\"好\\\"\"]}");
        assertNotNull(plan);
        assertEquals("aAb", plan.title);
        assertEquals("他说\"好\"", plan.captions.get(0));
    }

    @Test
    public void toleratesMissingTitleOrCaptions() {
        AiText.Plan plan = AiText.parsePlan("{\"picks\":[0,1]}");
        assertNotNull(plan);
        assertEquals("", plan.title);
        assertEquals(Arrays.asList(0, 1), plan.picks);
        assertTrue(plan.captions.isEmpty());
    }

    @Test
    public void rejectsContentWithoutPicks() {
        assertNull(AiText.parsePlan("模型拒绝回答"));
        assertNull(AiText.parsePlan("{\"title\":\"x\",\"picks\":[]}"));
        assertNull(AiText.parsePlan("{\"title\":\"x\"}"));
    }

    @Test
    public void ignoresNonNumericTokensInPicks() {
        AiText.Plan plan = AiText.parsePlan("{\"picks\":[0, \"x\", 2],\"title\":\"t\"}");
        assertNotNull(plan);
        assertEquals(Arrays.asList(0, 2), plan.picks);
    }

    @Test
    public void pickPromptMentionsPhotoCountAndJsonShape() {
        String prompt = AiText.pickPrompt(5, 3);
        assertTrue(prompt.contains("5"));
        assertTrue(prompt.contains("3"));
        assertTrue(prompt.contains("\"picks\""));
    }
}
