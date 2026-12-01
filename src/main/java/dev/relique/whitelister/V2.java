package dev.relique.whitelister;

import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;

/** Components V2 container (same look as the Relique bot): text inside a container, no side line by default. */
public final class V2 {
    private V2() {}

    /** Container with the text. Lines starting with "## " / "### " render as headings. */
    public static Container box(Settings s, String text) {
        if (text.length() > 3900) text = text.substring(0, 3900);
        Container c = Container.of(TextDisplay.of(text));
        java.awt.Color accent = s.accentColor();
        return accent == null ? c : c.withAccentColor(accent);
    }

    /** Container with a heading, a divider and a body. */
    public static Container titled(Settings s, String title, String body) {
        String b = body.length() > 3800 ? body.substring(0, 3800) : body;
        Container c = Container.of(TextDisplay.of("## " + title), Separator.createDivider(Separator.Spacing.SMALL), TextDisplay.of(b));
        java.awt.Color accent = s.accentColor();
        return accent == null ? c : c.withAccentColor(accent);
    }
}
