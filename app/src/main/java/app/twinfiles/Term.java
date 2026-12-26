package app.twinfiles;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Termux-like console over one long-lived shell (pipes, not a PTY). */
final class Term {
    private static java.lang.Process shell;
    private static boolean shellIsRoot;
    private static final StringBuilder log = new StringBuilder();
    private static final List<String> history = new ArrayList<>();
    private static TextView out, prompt;
    private static ScrollView scroll;

    static void open(MainActivity a, File dir, boolean root) {
        Dialog dialog = new Dialog(a, android.R.style.Theme_Black_NoTitleBar);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.BLACK);
        box.setFitsSystemWindows(true);
        out = mono(a);
        out.setText(log);
        out.setTextIsSelectable(true);
        prompt = mono(a);
        prompt.setText(root ? "# " : "$ ");
        EditText input = new EditText(a);
        input.setTypeface(Typeface.MONOSPACE);
        input.setTextSize(13);
        input.setTextColor(Color.WHITE);
        input.setBackground(null);
        input.setSingleLine();
        input.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.addView(out);
        content.addView(prompt);
        content.addView(input);
        scroll = new ScrollView(a);
        scroll.addView(content);
        box.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        input.setOnEditorActionListener((v, id, event) -> {
            if (event != null && event.getAction() != KeyEvent.ACTION_DOWN) return true;
            String command = input.getText().toString();
            input.setText("");
            if (command.trim().equals("clear")) { log.setLength(0); out.setText(""); return true; }
            if (!command.isEmpty()) history.add(command);
            print(prompt.getText() + command + "\n");
            send(a, root, command + "\nprintf '__P__%s\\n' \"$PWD\"\n");
            return true;
        });

        LinearLayout keys = new LinearLayout(a);
        int[] back = {0};
        for (String key : new String[]{"ESC", "TAB", "^C", "-", "/", "|", "UP", "DOWN", "LEFT", "RIGHT"}) {
            com.google.android.material.button.MaterialButton b = new com.google.android.material.button.MaterialButton(
                    new android.view.ContextThemeWrapper(a, R.style.App), null,
                    com.google.android.material.R.attr.materialIconButtonFilledTonalStyle);
            b.setText(key);
            b.setAllCaps(false);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(32, 0, 32, 0);
            b.setOnClickListener(v -> {
                int at = Math.max(0, input.getSelectionStart());
                if (key.equals("ESC")) { input.setText(""); back[0] = 0; }
                else if (key.equals("^C")) { stop(); print("^C\n"); start(a, root, dir); }
                else if (key.equals("LEFT")) input.setSelection(Math.max(0, at - 1));
                else if (key.equals("RIGHT")) input.setSelection(Math.min(input.length(), at + 1));
                else if (key.equals("UP") || key.equals("DOWN")) {
                    back[0] = Math.max(0, Math.min(history.size(), back[0] + (key.equals("UP") ? 1 : -1)));
                    input.setText(back[0] == 0 ? "" : history.get(history.size() - back[0]));
                    input.setSelection(input.length());
                } else input.getText().insert(at, key.equals("TAB") ? "\t" : key);
            });
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
            gap.setMargins(6, 0, 6, 0);
            keys.addView(b, gap);
        }
        HorizontalScrollView row = new HorizontalScrollView(a);
        row.addView(keys);
        box.addView(row);
        dialog.setContentView(box);
        dialog.getWindow().setWindowAnimations(android.R.style.Animation_InputMethod);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.setOnDismissListener(d -> a.reload());
        dialog.show();
        input.requestFocus();
        if (shell == null || !shell.isAlive() || shellIsRoot != root) { stop(); start(a, root, dir); }
    }

    private static TextView mono(MainActivity a) {
        TextView t = new TextView(a);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(13);
        t.setTextColor(Color.WHITE);
        return t;
    }

    private static void start(MainActivity a, boolean root, File dir) {
        try {
            java.lang.Process p;
            if (root) p = Access.start(null, dir);
            else {
                ProcessBuilder builder = new ProcessBuilder("sh").redirectErrorStream(true).directory(dir);
                builder.environment().put("HOME", a.getFilesDir().getPath());
                p = builder.start();
            }
            shell = p;
            shellIsRoot = root;
            send(a, root, "cd '" + dir.getPath().replace("'", "'\\''") + "'\n");
            new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    for (String line; (line = reader.readLine()) != null; ) {
                        String text = line.replaceAll("\u001B\\[[0-9;?]*[a-zA-Z]", "");
                        a.runOnUiThread(() -> {
                            int mark = text.indexOf("__P__");
                            if (mark < 0) { print(text + "\n"); return; }
                            if (mark > 0) print(text.substring(0, mark) + "\n");
                            prompt.setText(text.substring(mark + 5) + (root ? " # " : " $ "));
                        });
                    }
                } catch (IOException ignored) { }
            }).start();
        } catch (IOException e) { print(e.getMessage() + "\n"); }
    }

    private static void send(MainActivity a, boolean root, String text) {
        try {
            shell.getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
            shell.getOutputStream().flush();
        } catch (IOException | NullPointerException e) { print("Shell stopped. Press ^C to restart.\n"); }
    }

    private static void stop() {
        if (shell != null) shell.destroyForcibly();
        shell = null;
    }

    private static void print(String text) {
        log.append(text);
        if (log.length() > 30000) log.delete(0, log.length() - 20000);
        out.setText(log);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }
}
