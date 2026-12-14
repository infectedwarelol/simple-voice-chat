package de.maxhenkel.voicechat.voice.client.screenshare.capture;

public class CaptureException extends Exception {

    private final String translationKey;
    private final Object[] arguments;

    public CaptureException(String translationKey, Object... arguments) {
        super(translationKey);
        this.translationKey = translationKey;
        this.arguments = arguments.clone();
    }

    public String getTranslationKey() {
        return translationKey;
    }

    public Object[] getArguments() {
        return arguments.clone();
    }

}
