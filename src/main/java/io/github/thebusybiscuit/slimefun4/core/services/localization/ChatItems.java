package io.github.thebusybiscuit.slimefun4.core.services.localization;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import javax.annotation.Nonnull;

/**
 * Finds the items in a chat message, which are shown when a player hovers over its text.
 * The classes of the server are accessed via reflection, see {@link TooltipPackets}.
 */
class ChatItems {

    /**
     * Returns another version of an item, or the same instance if there is nothing to change.
     */
    @FunctionalInterface
    interface ItemRewriter {
        Object rewrite(Object item) throws ReflectiveOperationException;
    }

    private static final String TEXT_PACKAGE = "net.minecraft.network.chat.";

    private final Class<?> componentType = Class.forName(TEXT_PACKAGE + "Component");
    private final Method getStyle = componentType.getMethod("getStyle");
    private final Method getContents = componentType.getMethod("getContents");
    private final Method getSiblings = componentType.getMethod("getSiblings");

    private final Class<?> mutableType = Class.forName(TEXT_PACKAGE + "MutableComponent");
    private final Method create = mutableType.getMethod("create", Class.forName(TEXT_PACKAGE + "ComponentContents"));
    private final Method setStyle;
    private final Method append = mutableType.getMethod("append", componentType);

    private final Method getHoverEvent;
    private final Method withHoverEvent;
    private final Class<?> showItemType = Class.forName(TEXT_PACKAGE + "HoverEvent$ShowItem");
    private final Method getItem = showItemType.getMethod("item");
    private final Constructor<?> newShowItem;

    private final Class<?> translatableType = Class.forName(TEXT_PACKAGE + "contents.TranslatableContents");
    private final Method getKey = translatableType.getMethod("getKey");
    private final Method getFallback = translatableType.getMethod("getFallback");
    private final Method getArgs = translatableType.getMethod("getArgs");
    private final Constructor<?> newTranslatable =
            translatableType.getConstructor(String.class, String.class, Object[].class);

    ChatItems(@Nonnull Class<?> itemType) throws ReflectiveOperationException {
        Class<?> styleType = Class.forName(TEXT_PACKAGE + "Style");
        setStyle = mutableType.getMethod("setStyle", styleType);
        getHoverEvent = styleType.getMethod("getHoverEvent");
        withHoverEvent = styleType.getMethod("withHoverEvent", Class.forName(TEXT_PACKAGE + "HoverEvent"));
        newShowItem = showItemType.getConstructor(itemType);
    }

    boolean isText(Object value) {
        return componentType.isInstance(value);
    }

    /**
     * Rewrites all items in this text. The text itself is shared with other players, so it is never changed.
     *
     * @return The new text, or the same instance if no item was changed
     */
    @Nonnull
    Object rewrite(@Nonnull Object text, @Nonnull ItemRewriter rewriter) throws ReflectiveOperationException {
        Object style = getStyle.invoke(text);
        Object newStyle = rewriteStyle(style, rewriter);
        Object contents = getContents.invoke(text);
        Object newContents = rewriteContents(contents, rewriter);

        Object[] siblings = ((List<?>) getSiblings.invoke(text)).toArray();
        boolean changed = rewriteAll(siblings, rewriter) || newStyle != style || newContents != contents;

        if (!changed) {
            return text;
        }

        Object result = create.invoke(null, newContents);
        setStyle.invoke(result, newStyle);

        for (Object sibling : siblings) {
            append.invoke(result, sibling);
        }

        return result;
    }

    private @Nonnull Object rewriteStyle(@Nonnull Object style, @Nonnull ItemRewriter rewriter)
            throws ReflectiveOperationException {
        Object hover = getHoverEvent.invoke(style);

        if (!showItemType.isInstance(hover)) {
            return style;
        }

        Object item = getItem.invoke(hover);
        Object newItem = rewriter.rewrite(item);
        return newItem == item ? style : withHoverEvent.invoke(style, newShowItem.newInstance(newItem));
    }

    /**
     * The message of a player can be an argument of a translated text, such as "&lt;%s&gt; %s".
     */
    private @Nonnull Object rewriteContents(@Nonnull Object contents, @Nonnull ItemRewriter rewriter)
            throws ReflectiveOperationException {
        if (!translatableType.isInstance(contents)) {
            return contents;
        }

        Object[] args = ((Object[]) getArgs.invoke(contents)).clone();
        return rewriteAll(args, rewriter)
                ? newTranslatable.newInstance(getKey.invoke(contents), getFallback.invoke(contents), args)
                : contents;
    }

    private boolean rewriteAll(@Nonnull Object[] values, @Nonnull ItemRewriter rewriter)
            throws ReflectiveOperationException {
        boolean changed = false;

        for (int i = 0; i < values.length; i++) {
            if (isText(values[i])) {
                Object rewritten = rewrite(values[i], rewriter);
                changed |= rewritten != values[i];
                values[i] = rewritten;
            }
        }

        return changed;
    }
}
