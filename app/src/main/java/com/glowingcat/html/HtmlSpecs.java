/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The attributes the tag editor offers for each element. */
public final class HtmlSpecs {

    private HtmlSpecs() {}

    public enum Type { TEXT, URL, CHOICE, BOOL, COLOR }

    /** One attribute field in the tag editor. */
    public record Field(String name, Type type, List<String> choices) {
        public String label() {
            String[] parts = name.split("-");
            StringBuilder sb = new StringBuilder();
            for (String p : parts) {
                if (p.isEmpty()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
            }
            return sb.toString();
        }
    }

    /** An element: its attribute fields, whether it has content, and what to call that content. */
    public record Spec(String tag, List<Field> fields, boolean container, String contentLabel) {
        public boolean hasField(String name) {
            return field(name) != null;
        }

        public Field field(String name) {
            for (Field f : fields) if (f.name().equalsIgnoreCase(name)) return f;
            return null;
        }
    }

    /** Attributes that every element accepts. */
    public static final List<Field> COMMON = fields("id", "class", "style", "title", "lang", "dir=ltr,rtl,auto");

    private static final Map<String, Spec> SPECS = new HashMap<>();

    private static final String ALIGN = "align=left,center,right,justify";
    private static final String VALIGN = "valign=top,middle,bottom,baseline";
    private static final String HALIGN = "align=left,center,right,justify,char";

    static {
        // Head
        container("title", true, "Title");
        container("base", false, null, "href:url", "target=_blank,_self,_parent,_top");
        container("link", false, null, "rel=stylesheet,icon,alternate,preload,canonical,author,license,next,prev",
                "href:url", "type", "media", "hreflang", "sizes", "crossorigin=anonymous,use-credentials");
        container("meta", false, null, "name=viewport,description,keywords,author,robots,generator,theme-color",
                "http-equiv=content-type,refresh,content-language,default-style,x-ua-compatible",
                "content", "charset", "scheme");
        container("script", true, "Script", "src:url", "type", "async:bool", "defer:bool", "charset",
                "crossorigin=anonymous,use-credentials");
        container("noscript", true, "Content");
        container("style", true, "CSS", "type", "media");

        // Block
        container("p", true, "Text", ALIGN);
        container("div", true, "Content", ALIGN);
        container("hr", false, null, ALIGN, "size", "width", "noshade:bool", "color:color");
        for (int h = 1; h <= 6; h++) container("h" + h, true, "Text", ALIGN);
        container("address", true, "Text");
        container("blockquote", true, "Text", "cite:url");
        container("center", true, "Content");
        container("del", true, "Text", "cite:url", "datetime");
        container("ins", true, "Text", "cite:url", "datetime");
        container("pre", true, "Text", "width");

        // Lists
        container("ol", true, "Items", "type=1,a,A,i,I", "start", "reversed:bool");
        container("ul", true, "Items", "type=disc,circle,square");
        container("dl", true, "Items");
        container("menu", true, "Items");
        container("dir", true, "Items");
        container("li", true, "Text", "value", "type");
        container("dt", true, "Term");
        container("dd", true, "Definition");

        // Tables
        container("table", true, "Content", "border", "cellpadding", "cellspacing", "width", "summary", ALIGN,
                "bgcolor:color", "frame=void,above,below,hsides,lhs,rhs,vsides,box,border",
                "rules=none,groups,rows,cols,all");
        container("tr", true, "Cells", HALIGN, VALIGN, "bgcolor:color");
        container("td", true, "Text", "colspan", "rowspan", HALIGN, VALIGN, "width", "height", "bgcolor:color",
                "nowrap:bool", "headers", "abbr");
        container("th", true, "Text", "colspan", "rowspan", HALIGN, VALIGN, "width", "height", "bgcolor:color",
                "nowrap:bool", "scope=row,col,rowgroup,colgroup", "headers", "abbr");
        container("caption", true, "Text", "align=top,bottom,left,right");
        container("colgroup", true, "Columns", "span", "width", HALIGN, VALIGN);
        container("col", false, null, "span", "width", HALIGN, VALIGN);
        container("thead", true, "Rows", HALIGN, VALIGN);
        container("tbody", true, "Rows", HALIGN, VALIGN);
        container("tfoot", true, "Rows", HALIGN, VALIGN);

        // Forms
        container("form", true, "Content", "action:url", "method=get,post",
                "enctype=application/x-www-form-urlencoded,multipart/form-data,text/plain", "target=_blank,_self,_parent,_top",
                "name", "autocomplete=on,off", "accept-charset", "novalidate:bool");
        container("button", true, "Label", "name", "value", "type=button,submit,reset", "disabled:bool");
        container("fieldset", true, "Content", "name", "disabled:bool");
        container("legend", true, "Text", "align=top,bottom,left,right");
        container("label", true, "Text", "for");
        container("input", false, null,
                "type=text,password,checkbox,radio,submit,reset,button,file,hidden,image,email,number,tel,url,search,date,time,datetime-local,month,week,range,color",
                "name", "value", "size", "maxlength", "placeholder", "checked:bool", "disabled:bool", "readonly:bool",
                "required:bool", "min", "max", "step", "pattern", "src:url", "alt", "accept", "autocomplete=on,off");
        container("select", true, "Options", "name", "size", "multiple:bool", "disabled:bool", "required:bool");
        container("optgroup", true, "Options", "label", "disabled:bool");
        container("option", true, "Text", "value", "label", "selected:bool", "disabled:bool");
        container("textarea", true, "Text", "name", "rows", "cols", "placeholder", "wrap=soft,hard,off",
                "maxlength", "readonly:bool", "disabled:bool", "required:bool");

        // Inline
        container("a", true, "Text", "href:url", "name", "target=_blank,_self,_parent,_top",
                "rel=nofollow,noopener,noreferrer,external,author,license,next,prev", "type", "hreflang", "download");
        container("img", false, null, "src:url", "alt", "width", "height", "align=top,middle,bottom,left,right",
                "border", "hspace", "vspace", "usemap", "loading=lazy,eager", "srcset");
        container("object", true, "Fallback content", "data:url", "type", "width", "height", "name", "classid",
                "codebase", "usemap", "align=top,middle,bottom,left,right");
        container("map", true, "Areas", "name");
        container("area", false, null, "shape=rect,circle,poly,default", "coords", "href:url", "alt",
                "target=_blank,_self,_parent,_top", "nohref:bool");
        container("br", false, null, "clear=left,right,all,none");
        container("font", true, "Text", "face", "size", "color:color");
        container("basefont", false, null, "face", "size", "color:color");
        container("bdo", true, "Text", "dir=ltr,rtl");
        container("q", true, "Text", "cite:url");
        container("span", true, "Text");
        container("sup", true, "Text");
        container("sub", true, "Text");
        container("iframe", true, "Fallback content", "src:url", "name", "width", "height", "scrolling=auto,yes,no",
                "frameborder", "marginwidth", "marginheight", "allowfullscreen:bool");

        // Phrase and font style
        container("abbr", true, "Text");
        container("acronym", true, "Text");
        for (String t : new String[]{"cite", "code", "dfn", "em", "kbd", "samp", "strong", "var",
                "big", "small", "b", "i", "strike", "s", "tt", "u"}) {
            container(t, true, "Text");
        }

        // Frames
        container("frameset", true, "Frames", "rows", "cols", "border", "frameborder", "framespacing", "bordercolor:color");
        container("frame", false, null, "src:url", "name", "scrolling=auto,yes,no", "frameborder",
                "marginwidth", "marginheight", "noresize:bool");
        container("noframes", true, "Content");
    }

    private static void container(String tag, boolean container, String contentLabel, String... defs) {
        SPECS.put(tag, new Spec(tag, fields(defs), container, contentLabel));
    }

    private static List<Field> fields(String... defs) {
        List<Field> list = new ArrayList<>();
        for (String d : defs) {
            int eq = d.indexOf('=');
            int colon = d.indexOf(':');
            if (eq > 0) {
                list.add(new Field(d.substring(0, eq), Type.CHOICE, List.of(d.substring(eq + 1).split(","))));
            } else if (colon > 0) {
                list.add(new Field(d.substring(0, colon), Type.valueOf(d.substring(colon + 1).toUpperCase(Locale.ROOT)), List.of()));
            } else {
                list.add(new Field(d, Type.TEXT, List.of()));
            }
        }
        return list;
    }

    /** The spec for {@code tag}; unknown tags get one with no attribute fields. */
    public static Spec get(String tag) {
        String key = tag.toLowerCase(Locale.ROOT);
        Spec s = SPECS.get(key);
        return s != null ? s : new Spec(key, List.of(), !HtmlScanner.isVoid(key), "Content");
    }

    public static boolean isKnown(String tag) {
        return SPECS.containsKey(tag.toLowerCase(Locale.ROOT));
    }
}
