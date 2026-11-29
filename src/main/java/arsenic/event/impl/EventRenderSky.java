package arsenic.event.impl;

import arsenic.event.types.CancellableEvent;

/**
 * The sky is about to be drawn (RenderGlobal.renderSky), before the terrain. Cancel it to replace the vanilla sky:
 * what you draw here ends up behind everything else, with no depth tricks. {@link Post} follows the vanilla sky
 * when it was not cancelled.
 */
public class EventRenderSky extends CancellableEvent {

    public final float partialTicks;

    public EventRenderSky(float partialTicks) {
        this.partialTicks = partialTicks;
    }

    /** After the vanilla sky was drawn (not posted when {@link EventRenderSky} was cancelled). */
    public static class Post implements arsenic.event.types.Event {
        public final float partialTicks;

        public Post(float partialTicks) {
            this.partialTicks = partialTicks;
        }
    }
}
