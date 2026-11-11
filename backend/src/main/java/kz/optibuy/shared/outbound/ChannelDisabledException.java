package kz.optibuy.shared.outbound;

/** The channel is switched off on this installation ({@code MAIL_ENABLED} or {@code SMS_ENABLED} is false). */
public class ChannelDisabledException extends RuntimeException {

    private final Channel channel;

    public ChannelDisabledException(Channel channel) {
        super(channel + " is disabled", null, false, false);
        this.channel = channel;
    }

    public Channel channel() {
        return channel;
    }
}
