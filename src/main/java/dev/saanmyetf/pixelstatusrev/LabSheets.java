package dev.saanmyetf.pixelstatusrev;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import org.json.JSONException;
import org.json.JSONObject;

/** Native screens opened by the bundled local settings panel. */
public final class LabSheets {
    private static final String[] LANGUAGES = {"system", "pt", "en", "es"};
    private static final String[] LANGUAGE_NAMES = {"", "Português", "English", "Español"};
    private final Activity activity;
    private final WebView webView;
    private Dialog shown;

    public LabSheets(Activity activity, WebView webView) {
        this.activity = activity;
        this.webView = webView;
    }

    @JavascriptInterface
    public String versionName() {
        try {
            return activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
            return "";
        }
    }

    @JavascriptInterface
    public void chooseLanguage(String current, String language, String palette) {
        activity.runOnUiThread(() -> {
            if (!hostReady()) return;
            Colors colors = new Colors(palette);
            Sheet sheet = sheet(text(language, "Idioma", "Language", "Idioma"), colors);
            for (int i = 0; i < LANGUAGES.length; i++) {
                String option = LANGUAGES[i];
                boolean selected = option.equals(current);
                String label = i == 0 ? text(language, "Sistema", "System", "Sistema") : LANGUAGE_NAMES[i];
                Button button = action(selected ? label + "   ✓" : label,
                        selected ? colors.primary : colors.tile, selected ? colors.onPrimary : colors.ink,
                        selected || i == 0 ? 24 : 8, selected || i == LANGUAGES.length - 1 ? 24 : 8);
                button.setSelected(selected);
                button.setContentDescription(selected
                        ? label + ", " + text(language, "selecionado", "selected", "seleccionado") : label);
                button.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                    @Override
                    public void onInitializeAccessibilityNodeInfo(View host,
                            android.view.accessibility.AccessibilityNodeInfo info) {
                        super.onInitializeAccessibilityNodeInfo(host, info);
                        info.setClassName("android.widget.RadioButton");
                        info.setCheckable(true);
                        info.setChecked(selected);
                    }
                });
                button.setOnClickListener(v -> {
                    sheet.dialog.dismiss();
                    webView.evaluateJavascript("window.applyNativeLanguage(" + JSONObject.quote(option) + ")", null);
                });
                add(sheet.body, button, 4);
            }
            closeButton(sheet, language, colors);
            display(sheet);
        });
    }

    @JavascriptInterface
    public void showCredits(String language, String palette) {
        activity.runOnUiThread(() -> {
            if (!hostReady()) return;
            Colors colors = new Colors(palette);
            Sheet sheet = sheet(text(language, "Créditos", "Credits", "Créditos"), colors);
            LinearLayout hero = column(dp(16));
            hero.setBackground(shape(colors.tonal, 28, 20));
            LinearLayout profile = new LinearLayout(activity);
            profile.setGravity(Gravity.CENTER_VERTICAL);
            ImageView avatar = new ImageView(activity);
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.setBackground(shape(colors.primary, 22, 22));
            avatar.setClipToOutline(true);
            avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            try (InputStream image = activity.getAssets().open("credits/saanmye.jpg")) {
                avatar.setImageBitmap(BitmapFactory.decodeStream(image));
            } catch (IOException ignored) { }
            profile.addView(avatar, new LinearLayout.LayoutParams(dp(64), dp(64)));
            LinearLayout identity = column(0);
            LinearLayout.LayoutParams identityParams = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            identityParams.setMarginStart(dp(14));
            profile.addView(identity, identityParams);
            add(identity, label("SaanMye", 22, colors.ink, true), 0);
            add(identity, label(text(language, "Desenvolvimento e adaptação para One UI",
                    "Development and One UI adaptation", "Desarrollo y adaptación para One UI"),
                    14, colors.muted, false), 2);
            add(hero, profile, 0);

            LinearLayout links = new LinearLayout(activity);
            addLink(links, "GitHub", "https://github.com/SaanMye", colors);
            addLink(links, "Telegram", "https://t.me/SaanMyetf", colors);
            add(hero, links, 14);
            add(sheet.body, hero, 0);

            credit(sheet, "Flexy · Pixel Status Icons", text(language, "Motor original de ícones",
                    "Original icon engine", "Motor original de iconos"), colors);
            credit(sheet, "Halcyon · Moto G84", text(language, "Referência dos vetores de rede",
                    "Mobile network vector reference", "Referencia de vectores de red móvil"), colors);
            credit(sheet, "OnyxSU · Essentials · aShellYou", text(language, "Referências de interface",
                    "Interface references", "Referencias de interfaz"), colors);
            closeButton(sheet, language, colors);
            display(sheet);
        });
    }

    private boolean hostReady() {
        return !activity.isFinishing() && !activity.isDestroyed() && webView.isAttachedToWindow();
    }

    private Sheet sheet(String title, Colors colors) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(title);
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setBackground(shape(colors.surface, 32, 28));
        scroll.setClipToOutline(true);
        LinearLayout content = column(dp(20));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        View handle = new View(activity);
        handle.setBackground(shape(colors.muted, 4, 4));
        handle.setAlpha(.48f);
        LinearLayout.LayoutParams handleSize = new LinearLayout.LayoutParams(dp(32), dp(4));
        handleSize.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(handle, handleSize);
        TextView heading = label(title, 28, colors.ink, true);
        heading.setAccessibilityHeading(true);
        add(content, heading, 16);
        LinearLayout body = column(0);
        add(content, body, 14);
        dialog.setContentView(scroll);
        dialog.setCanceledOnTouchOutside(true);
        return new Sheet(dialog, body);
    }

    private void display(Sheet sheet) {
        if (shown != null) shown.dismiss();
        Dialog dialog = sheet.dialog;
        shown = dialog;
        dialog.setOnDismissListener(d -> { if (shown == dialog) shown = null; });
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(.42f);
        window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dialog.show();
        int width = activity.getResources().getDisplayMetrics().widthPixels;
        int height = activity.getResources().getDisplayMetrics().heightPixels;
        int sheetWidth = Math.max(dp(160), Math.min(dp(560), width - dp(16)));
        window.getDecorView().measure(
                View.MeasureSpec.makeMeasureSpec(sheetWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(Math.round(height * .85f), View.MeasureSpec.AT_MOST));
        int measured = window.getDecorView().getMeasuredHeight();
        window.setLayout(sheetWidth, measured > 0 ? measured : ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void credit(Sheet sheet, String name, String detail, Colors colors) {
        LinearLayout block = column(dp(13));
        block.setBackground(shape(colors.tile, 16, 16));
        add(block, label(name, 16, colors.ink, true), 0);
        add(block, label(detail, 13, colors.muted, false), 3);
        add(sheet.body, block, 6);
    }

    private void addLink(LinearLayout row, String title, String url, Colors colors) {
        Button link = action(title, colors.surface, colors.ink, 24, 24);
        link.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() > 0) params.setMarginStart(dp(6));
        row.addView(link, params);
        link.setOnClickListener(v -> {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (ActivityNotFoundException ignored) {
                // The credits remain available with no browser installed.
            }
        });
    }

    private void closeButton(Sheet sheet, String language, Colors colors) {
        Button close = action(text(language, "Fechar", "Close", "Cerrar"), colors.tonal, colors.ink, 24, 24);
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> sheet.dialog.dismiss());
        add(sheet.body, close, 14);
    }

    private LinearLayout column(int padding) {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(padding, padding, padding, padding);
        return layout;
    }

    private void add(LinearLayout parent, View view, int marginTop) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(marginTop);
        parent.addView(view, params);
    }

    private TextView label(String text, float size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return view;
    }

    private Button action(String text, int fill, int ink, float top, float bottom) {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setText(text);
        button.setTextColor(ink);
        button.setTextSize(16);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setPadding(dp(17), dp(8), dp(17), dp(8));
        button.setMinimumHeight(dp(54));
        button.setStateListAnimator(null);
        int ripple = (ink & 0xffffff) | 0x25000000;
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),
                shape(fill, top, bottom), null));
        return button;
    }

    private GradientDrawable shape(int color, float top, float bottom) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        float a = dp(top);
        float b = dp(bottom);
        drawable.setCornerRadii(new float[]{a,a,a,a,b,b,b,b});
        return drawable;
    }

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static String text(String language, String pt, String en, String es) {
        return "pt".equals(language) ? pt : "es".equals(language) ? es : en;
    }

    private static final class Sheet {
        final Dialog dialog;
        final LinearLayout body;

        Sheet(Dialog dialog, LinearLayout body) {
            this.dialog = dialog;
            this.body = body;
        }
    }

    private static final class Colors {
        final int surface, tile, tonal, ink, muted, primary, onPrimary;

        Colors(String palette) {
            JSONObject tokens;
            try { tokens = new JSONObject(palette); }
            catch (JSONException | NullPointerException ignored) { tokens = new JSONObject(); }
            surface = color(tokens, "surface", "#271d22");
            tile = color(tokens, "tile", "#34252d");
            tonal = color(tokens, "tonal", "#493039");
            ink = color(tokens, "ink", "#fff0f5");
            muted = color(tokens, "muted", "#ddbdca");
            primary = color(tokens, "primary", "#ffafc4");
            onPrimary = color(tokens, "on-primary", "#50132b");
        }

        private static int color(JSONObject tokens, String key, String fallback) {
            String value = tokens.optString(key);
            return Color.parseColor(value.matches("#[0-9a-fA-F]{6}") ? value : fallback);
        }
    }
}
