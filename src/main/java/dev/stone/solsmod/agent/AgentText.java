package dev.stone.solsmod.agent;

import java.net.URI;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/** The code agent writes for Discord: its bold, code and links as Minecraft chat shows them. */
final class AgentText {
    private static final Pattern PART = Pattern.compile(
        "```(?:[a-zA-Z0-9]*\\n)?(?<block>[\\s\\S]*?)```"
            + "|`(?<code>[^`\\n]+)`"
            + "|\\*\\*(?<bold>.+?)\\*\\*"
            + "|\\[(?<label>[^\\]\\n]+)]\\(<?(?<target>https?://[^\\s)>]+)>?\\)"
            + "|<?(?<link>https?://[^\\s<>)\\]]+)>?"
            + "|<a?:(?<emoji>\\w+):\\d+>");

    static MutableComponent of(String text) {
        return parts(text, Style.EMPTY.withColor(ChatFormatting.WHITE));
    }

    private static MutableComponent parts(String text, Style plain) {
        MutableComponent all = Component.empty();
        Matcher m = PART.matcher(text);
        int from = 0;
        while (m.find()) {
            add(all, text.substring(from, m.start()), plain);
            from = m.end();
            if (m.group("block") != null) {
                add(all, m.group("block").strip(), copy(m.group("block").strip()).apply(plain));
            } else if (m.group("code") != null) {
                add(all, m.group("code"), copy(m.group("code")).apply(plain));
            } else if (m.group("bold") != null) {
                all.append(parts(m.group("bold"), plain.withBold(true)));
            } else if (m.group("label") != null) {
                add(all, m.group("label"), link(m.group("target")).apply(plain));
            } else if (m.group("link") != null) {
                // the end of the sentence isn't part of the link
                String url = m.group("link").replaceAll("[.,;:!?*]+$", "");
                add(all, url, link(url).apply(plain));
                add(all, m.group("link").substring(url.length()), plain);
            } else {
                add(all, ":" + m.group("emoji") + ":", plain);
            }
        }
        add(all, text.substring(from), plain);
        return all;
    }

    private static void add(MutableComponent to, String text, Style style) {
        if (!text.isEmpty()) {
            to.append(Component.literal(text).withStyle(style));
        }
    }

    private static UnaryOperator<Style> copy(String text) {
        return s -> s.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent.CopyToClipboard(text))
            .withHoverEvent(new HoverEvent.ShowText(Component.literal("Click to copy")));
    }

    static UnaryOperator<Style> link(String url) {
        return s -> {
            try {
                return s.withColor(ChatFormatting.AQUA).withUnderlined(true).withClickEvent(new ClickEvent.OpenUrl(URI.create(url)))
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal(url)));
            } catch (IllegalArgumentException e) {
                return s; // not a link after all
            }
        };
    }

    private AgentText() {
    }
}
