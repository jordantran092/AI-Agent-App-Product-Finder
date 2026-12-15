package com.eecs3311.productfinder.cli;

import com.eecs3311.productfinder.domain.chat.ChatState;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextChatCommandsTests {

    @Test
    void findsACommandMixedWithTextInAnyCase() {
        assertThat(TextChatCommands.containsCommand("The requirements look right. /confirm")).isTrue();
        assertThat(TextChatCommands.containsCommand("Okay, let's try again. /RETRY")).isTrue();
        assertThat(TextChatCommands.containsCommand("/buywait within a week")).isTrue();
    }

    @Test
    void aSlashInsideAWordOrPlainTextIsNotACommand() {
        assertThat(TextChatCommands.containsCommand("A laptop like example.com/confirmed-deals")).isFalse();
        assertThat(TextChatCommands.containsCommand("I need a laptop under $1000.")).isFalse();
        assertThat(TextChatCommands.containsCommand("and/or a tablet")).isFalse();
    }

    @Test
    void theConfirmingReplyIsTheHint() {
        assertThat(TextChatCommands.invalidInputReply(ChatState.CONFIRMING))
                .isEqualTo("/confirm, /cancel, or clarify your requirements");
    }
}
