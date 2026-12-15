package com.eecs3311.productfinder.cli;

import com.eecs3311.productfinder.domain.chat.ChatState;

import java.util.regex.Pattern;

/**
 * Slash-command rules shared by the text interfaces: the CLI and the KUMA eval mode. The web app uses
 * buttons instead, so none of this text reaches it.
 */
public final class TextChatCommands {

    /** What may be sent while requirements await confirmation. */
    public static final String CONFIRMING_HINT = "/confirm, /cancel, or clarify your requirements";

    /** A chat command at the start of a message or after whitespace; a slash inside a word is not one. */
    private static final Pattern COMMAND = Pattern.compile(
            "(^|\\s)/(confirm|cancel|retry|buywait|save|back)\\b", Pattern.CASE_INSENSITIVE);

    private TextChatCommands() {
    }

    /**
     * True when the message contains a command. Callers handle a command sent on its own first, so a
     * match here means text mixed with a command, which is invalid input.
     */
    public static boolean containsCommand(String text) {
        return COMMAND.matcher(text).find();
    }

    /** Reply to text mixed with a command; the chat state is left as it was. */
    public static String invalidInputReply(ChatState state) {
        return switch (state) {
            case CONFIRMING -> CONFIRMING_HINT;
            case PRESENTING -> "Send a command such as /retry on its own, or describe a new request.";
            case GATHERING, SEARCHING -> "Send a command on its own, or describe the product you're looking for.";
        };
    }
}
