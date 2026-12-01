package io.github.mbero.mb2e.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class VideoSettingsTest {

    private static VideoSettings.Read read(String... frontMatterLines) {
        return VideoSettings.read("---\n" + String.join("\n", frontMatterLines) + "\n---\nBody.\n");
    }

    @Test
    void theFourFlatDottedKeysAreRead() {
        VideoSettings.Read read = read("title: X", "video.lang: en", "video.length: short",
                "video.voice: \"Owner\"", "video.revision: 3");
        assertThat(read.problem()).isNull();
        assertThat(read.lang()).isEqualTo("en");
        assertThat(read.length()).isEqualTo("short");
        assertThat(read.voice()).isEqualTo("Owner");
        assertThat(read.revision()).isEqualTo(3);
    }

    @Test
    void onlyTheRevisionIsRequiredAndAMissingOptionalSettingIsEmpty() {
        VideoSettings.Read read = read("video.revision: 1");
        assertThat(read.problem()).isNull();
        assertThat(read.lang()).isEmpty();
        assertThat(read.length()).isEmpty();
        assertThat(read.voice()).isEmpty();
        assertThat(read("video.lang: en").problem()).isEqualTo("video.revision is missing");
        assertThat(VideoSettings.read("No front matter.\n").problem()).isEqualTo("video.revision is missing");
        assertThat(VideoSettings.read("---\nvideo.revision: 1\nno closing line\n").problem())
                .isEqualTo("video.revision is missing");
    }

    @Test
    void aRevisionMustBeAPositiveWholeNumber() {
        for (String bad : new String[] {"0", "-1", "abc", "1.5", "01", "1234567890"}) {
            assertThat(read("video.revision: " + bad).problem())
                    .as(bad).isEqualTo("video.revision must be a positive whole number, not '" + bad + "'");
        }
        assertThat(read("video.revision: '7'").revision()).isEqualTo(7);
    }

    @Test
    void theLengthIsShortOrStandard() {
        assertThat(read("video.revision: 1", "video.length: standard").length()).isEqualTo("standard");
        assertThat(read("video.revision: 1", "video.length: Long").problem())
                .isEqualTo("video.length must be short or standard, not 'Long'");
    }

    @Test
    void theLanguageIsALanguageCode() {
        assertThat(read("video.revision: 1", "video.lang: pl-PL").lang()).isEqualTo("pl-PL");
        assertThat(read("video.revision: 1", "video.lang: Polish").problem())
                .isEqualTo("video.lang must be a language code such as en or pl, not 'Polish'");
    }

    @Test
    void aVoiceIsOneShortName() {
        assertThat(read("video.revision: 1", "video.voice: " + "v".repeat(65)).problem())
                .isEqualTo("video.voice must be at most 64 characters");
    }

    @Test
    void anUnknownOrRepeatedVideoKeyIsNamed() {
        assertThat(read("video.revison: 1").problem()).isEqualTo("video.revison is not a video setting");
        assertThat(read("video.revision: 1", "video.revision: 2").problem())
                .isEqualTo("video.revision appears twice");
    }

    @Test
    void otherKeysAndIndentedLinesAreIgnored() {
        VideoSettings.Read read = read("tags:", "  - video.revision: 9", "videos: x", "video.revision: 2");
        assertThat(read.problem()).isNull();
        assertThat(read.revision()).isEqualTo(2);
    }
}
