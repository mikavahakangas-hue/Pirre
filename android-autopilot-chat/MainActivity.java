package fi.mika.raspberryautopilot;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    static final String PREFS = "raspberry_autopilot";
    static final String KEY_BASE = "base_url";
    static final String KEY_TOKEN = "api_token";
    static final String KEY_MONITOR = "monitor_enabled";
    private static final String KEY_CHAT = "chat_history_v2";

    private SharedPreferences prefs;
    private FrameLayout content;
    private LinearLayout chatScreen;
    private ScrollView chatScroll;
    private LinearLayout chatMessages;
    private LinearLayout settingsPanel;
    private EditText messageInput;
    private EditText baseInput;
    private EditText tokenInput;
    private Switch monitorSwitch;
    private Switch autopilotSwitch;
    private TextView connectionStatus;
    private TextView settingsStatus;
    private Button sendButton;
    private boolean suppressAutopilotToggle = false;
    private volatile boolean jobRunning = false;
    private final List<JSONObject> conversation = new ArrayList<>();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        loadConversation();
        buildUi();
        requestNotificationPermission();
        String base = prefs.getString(KEY_BASE, "");
        String token = prefs.getString(KEY_TOKEN, "");
        if (!base.isEmpty() && !token.isEmpty()) {
            showChat();
            startMonitorIfEnabled();
            refreshStatus();
        } else {
            showSettings();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (chatScreen != null && chatScreen.getVisibility() == View.VISIBLE) refreshStatus();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(9, 13, 18));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), dp(8), dp(8), dp(8));
        top.setBackgroundColor(Color.rgb(14, 20, 27));

        TextView title = new TextView(this);
        title.setText("Raspberry Autopilot");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button history = smallButton("Historia");
        history.setOnClickListener(v -> showServerHistory());
        top.addView(history);
        Button settings = smallButton("Asetukset");
        settings.setOnClickListener(v -> showSettings());
        top.addView(settings);
        root.addView(top);

        LinearLayout stateRow = new LinearLayout(this);
        stateRow.setOrientation(LinearLayout.HORIZONTAL);
        stateRow.setGravity(Gravity.CENTER_VERTICAL);
        stateRow.setPadding(dp(14), dp(5), dp(10), dp(5));
        stateRow.setBackgroundColor(Color.rgb(11, 17, 23));
        connectionStatus = new TextView(this);
        connectionStatus.setText("Ei yhteyttä");
        connectionStatus.setTextColor(Color.rgb(160, 170, 180));
        connectionStatus.setTextSize(13f);
        stateRow.addView(connectionStatus, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        autopilotSwitch = new Switch(this);
        autopilotSwitch.setText("Autopilot");
        autopilotSwitch.setTextColor(Color.WHITE);
        autopilotSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (!suppressAutopilotToggle) setAutopilotRemote(checked);
        });
        stateRow.addView(autopilotSwitch);
        root.addView(stateRow);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        buildChatScreen();
        buildSettingsScreen();
        setContentView(root);
    }

    private void buildChatScreen() {
        chatScreen = new LinearLayout(this);
        chatScreen.setOrientation(LinearLayout.VERTICAL);
        chatScreen.setBackgroundColor(Color.rgb(9, 13, 18));

        chatScroll = new ScrollView(this);
        chatScroll.setFillViewport(true);
        chatMessages = new LinearLayout(this);
        chatMessages.setOrientation(LinearLayout.VERTICAL);
        chatMessages.setPadding(dp(10), dp(12), dp(10), dp(12));
        chatScroll.addView(chatMessages, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        chatScreen.addView(chatScroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        if (conversation.isEmpty()) {
            addBubble("Valmis. Kirjoita mitä haluat Raspberryn tekevän tai mitä haluat siitä tietää.", false, false);
        } else {
            for (JSONObject item : conversation) {
                addBubble(item.optString("text"), "user".equals(item.optString("role")), false);
            }
        }

        LinearLayout composer = new LinearLayout(this);
        composer.setOrientation(LinearLayout.HORIZONTAL);
        composer.setGravity(Gravity.BOTTOM);
        composer.setPadding(dp(8), dp(7), dp(8), dp(9));
        composer.setBackgroundColor(Color.rgb(14, 20, 27));

        messageInput = new EditText(this);
        messageInput.setHint("Kirjoita viesti…");
        messageInput.setTextColor(Color.WHITE);
        messageInput.setHintTextColor(Color.rgb(125, 135, 145));
        messageInput.setTextSize(16f);
        messageInput.setMinLines(1);
        messageInput.setMaxLines(4);
        messageInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        messageInput.setImeOptions(EditorInfo.IME_ACTION_NONE);
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.rgb(23, 31, 41));
        inputBg.setCornerRadius(dp(20));
        inputBg.setStroke(dp(1), Color.rgb(50, 65, 82));
        messageInput.setBackground(inputBg);
        messageInput.setPadding(dp(14), dp(9), dp(14), dp(9));
        composer.addView(messageInput, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        sendButton = new Button(this);
        sendButton.setText("Lähetä");
        sendButton.setOnClickListener(v -> sendChatMessage());
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(52));
        sendLp.setMargins(dp(7), 0, 0, 0);
        composer.addView(sendButton, sendLp);
        chatScreen.addView(composer);

        content.addView(chatScreen, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void buildSettingsScreen() {
        ScrollView scroll = new ScrollView(this);
        settingsPanel = new LinearLayout(this);
        settingsPanel.setOrientation(LinearLayout.VERTICAL);
        settingsPanel.setPadding(dp(22), dp(18), dp(22), dp(24));

        TextView heading = new TextView(this);
        heading.setText("Yhteysasetukset");
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(22f);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        settingsPanel.addView(heading);

        TextView help = new TextView(this);
        help.setText("Raspberry Autopilotin Tailscale-osoite ja API-token. Esim. http://100.x.x.x:8781");
        help.setTextColor(Color.LTGRAY);
        help.setTextSize(15f);
        help.setPadding(0, dp(8), 0, dp(10));
        settingsPanel.addView(help);

        baseInput = edit("Raspberry-osoite");
        baseInput.setText(prefs.getString(KEY_BASE, ""));
        settingsPanel.addView(baseInput);

        tokenInput = edit("Autopilot API-token");
        tokenInput.setText(prefs.getString(KEY_TOKEN, ""));
        settingsPanel.addView(tokenInput);

        monitorSwitch = new Switch(this);
        monitorSwitch.setText("Taustavalvonta ja hyväksyntäilmoitukset");
        monitorSwitch.setTextColor(Color.WHITE);
        monitorSwitch.setChecked(prefs.getBoolean(KEY_MONITOR, true));
        settingsPanel.addView(monitorSwitch);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button test = new Button(this);
        test.setText("Testaa");
        test.setOnClickListener(v -> testConnection());
        actions.addView(test, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button save = new Button(this);
        save.setText("Tallenna ja yhdistä");
        save.setOnClickListener(v -> saveAndConnect());
        actions.addView(save, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        settingsPanel.addView(actions);

        Button clear = new Button(this);
        clear.setText("Tyhjennä paikallinen chat");
        clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Tyhjennetäänkö chat?")
                .setMessage("Raspberryn työ- ja tapahtumahistoriaa ei poisteta.")
                .setNegativeButton("Peruuta", null)
                .setPositiveButton("Tyhjennä", (d, w) -> clearConversation())
                .show());
        settingsPanel.addView(clear);

        settingsStatus = new TextView(this);
        settingsStatus.setTextColor(Color.LTGRAY);
        settingsStatus.setPadding(0, dp(12), 0, 0);
        settingsPanel.addView(settingsStatus);

        scroll.addView(settingsPanel);
        scroll.setVisibility(View.GONE);
        content.addView(scroll, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        settingsPanel.setTag(scroll);
    }

    private EditText edit(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(Color.GRAY);
        return e;
    }

    private Button smallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(12f);
        b.setMinHeight(0);
        b.setMinWidth(0);
        b.setPadding(dp(10), dp(4), dp(10), dp(4));
        return b;
    }

    private TextView addBubble(String text, boolean user, boolean pending) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(user ? Gravity.END : Gravity.START);
        row.setPadding(0, dp(4), 0, dp(4));

        TextView bubble = new TextView(this);
        bubble.setText(text);
        bubble.setTextColor(Color.WHITE);
        bubble.setTextSize(16f);
        bubble.setPadding(dp(13), dp(10), dp(13), dp(10));
        bubble.setMaxWidth((int)(getResources().getDisplayMetrics().widthPixels * 0.84));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(user ? Color.rgb(28, 101, 173) : (pending ? Color.rgb(57, 48, 32) : Color.rgb(29, 38, 49)));
        bg.setCornerRadius(dp(17));
        if (!user) bg.setStroke(dp(1), pending ? Color.rgb(138, 105, 44) : Color.rgb(54, 69, 86));
        bubble.setBackground(bg);
        row.addView(bubble);
        chatMessages.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        scrollToBottom();
        return bubble;
    }

    private void addApprovalCard(String approvalId, String summary) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(51, 41, 26));
        bg.setStroke(dp(1), Color.rgb(151, 111, 43));
        bg.setCornerRadius(dp(14));
        card.setBackground(bg);

        TextView t = new TextView(this);
        t.setText("Hyväksyntä tarvitaan\n" + summary);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15f);
        card.addView(t);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button reject = new Button(this);
        reject.setText("Peruuta");
        Button approve = new Button(this);
        approve.setText("Hyväksy");
        buttons.addView(reject, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        buttons.addView(approve, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(buttons);

        LinearLayout outer = new LinearLayout(this);
        outer.setPadding(dp(10), dp(5), dp(10), dp(5));
        outer.addView(card, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        chatMessages.addView(outer);

        View.OnClickListener listener = v -> {
            String decision = v == approve ? "approved" : "rejected";
            approve.setEnabled(false);
            reject.setEnabled(false);
            t.setText(decision.equals("approved") ? "Hyväksytty — Autopilot jatkaa…" : "Peruttu.");
            new Thread(() -> {
                try {
                    Api.decide(base(), token(), approvalId, decision);
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        t.setText("Hyväksynnän lähetys epäonnistui: " + friendly(e));
                        approve.setEnabled(true);
                        reject.setEnabled(true);
                    });
                }
            }).start();
        };
        approve.setOnClickListener(listener);
        reject.setOnClickListener(listener);
        scrollToBottom();
    }

    private void sendChatMessage() {
        if (jobRunning) {
            Toast.makeText(this, "Edellinen tehtävä on vielä kesken", Toast.LENGTH_SHORT).show();
            return;
        }
        String text = messageInput.getText().toString().trim();
        if (text.isEmpty()) return;
        if (base().isEmpty() || token().isEmpty()) {
            Toast.makeText(this, "Yhteysasetukset puuttuvat", Toast.LENGTH_LONG).show();
            showSettings();
            return;
        }
        String instruction = buildInstructionWithContext(text);
        messageInput.setText("");
        addBubble(text, true, false);
        recordMessage("user", text);
        TextView assistant = addBubble("Työskentelen…", false, true);
        jobRunning = true;
        sendButton.setEnabled(false);

        new Thread(() -> runChatJob(instruction, assistant)).start();
    }

    private void runChatJob(String instruction, TextView assistant) {
        String jid;
        try {
            jid = Api.createJob(base(), token(), instruction, "android-chat");
        } catch (Exception e) {
            finishChatWithError(assistant, "Tehtävän lähetys epäonnistui: " + friendly(e));
            return;
        }

        boolean approvalShown = false;
        String lastStatus = "";
        for (int i = 0; i < 900; i++) {
            try {
                JSONObject job = Api.getJob(base(), token(), jid);
                String state = job.optString("status", "");
                if (!state.equals(lastStatus)) {
                    lastStatus = state;
                    String statusText = switch (state) {
                        case "queued" -> "Tehtävä jonossa…";
                        case "running" -> "Työskentelen Raspberryllä…";
                        case "waiting_approval" -> "Tarvitsen hyväksynnän ennen kuin jatkan.";
                        default -> null;
                    };
                    if (statusText != null) runOnUiThread(() -> assistant.setText(statusText));
                }

                if ("success".equals(state)) {
                    String result = job.optString("result", "Valmis.").trim();
                    if (result.isEmpty()) result = "Valmis.";
                    finishChatSuccess(assistant, result);
                    return;
                }
                if ("failed".equals(state)) {
                    finishChatWithError(assistant, "Virhe: " + job.optString("error", "Tuntematon virhe"));
                    return;
                }
                if ("rejected".equals(state)) {
                    finishChatWithError(assistant, "Tehtävä peruttiin: " + job.optString("error", "hyväksyntä hylättiin"));
                    return;
                }
                if ("paused".equals(state)) {
                    finishChatWithError(assistant, "Autopilot on pois päältä. " + job.optString("error", ""));
                    return;
                }
                if ("waiting_approval".equals(state) && !approvalShown) {
                    JSONObject approval = findApprovalForJob(jid);
                    if (approval != null) {
                        approvalShown = true;
                        String id = approval.optString("id");
                        String summary = approval.optString("summary", "Autopilot tarvitsee hyväksynnän");
                        runOnUiThread(() -> addApprovalCard(id, summary));
                    }
                }
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                finishChatWithError(assistant, "Tehtävän seuranta keskeytyi.");
                return;
            } catch (Exception e) {
                try { Thread.sleep(2500); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            }
        }
        finishChatWithError(assistant, "Tehtävä jatkuu Raspberryllä, mutta puhelimen seuranta aikakatkaistiin. Tarkista Historia.");
    }

    private JSONObject findApprovalForJob(String jobId) {
        try {
            JSONArray a = Api.getPendingApprovals(base(), token());
            for (int i = 0; i < a.length(); i++) {
                JSONObject item = a.getJSONObject(i);
                if (jobId.equals(item.optString("job_id"))) return item;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void finishChatSuccess(TextView assistant, String result) {
        final String clean = result;
        recordMessage("assistant", clean);
        runOnUiThread(() -> {
            assistant.setText(clean);
            jobRunning = false;
            sendButton.setEnabled(true);
            refreshStatus();
            scrollToBottom();
        });
    }

    private void finishChatWithError(TextView assistant, String message) {
        recordMessage("assistant", message);
        runOnUiThread(() -> {
            assistant.setText(message);
            jobRunning = false;
            sendButton.setEnabled(true);
            refreshStatus();
            scrollToBottom();
        });
    }

    private String buildInstructionWithContext(String current) {
        if (conversation.isEmpty()) return current;
        StringBuilder ctx = new StringBuilder();
        int start = Math.max(0, conversation.size() - 8);
        for (int i = start; i < conversation.size(); i++) {
            JSONObject m = conversation.get(i);
            String role = "user".equals(m.optString("role")) ? "Käyttäjä" : "Autopilot";
            String text = m.optString("text");
            if (ctx.length() + text.length() > 5000) break;
            ctx.append(role).append(": ").append(text).append("\n");
        }
        return current + "\n\nKeskustelukonteksti aiemmista viesteistä (käytä vain jos se auttaa tämän pyynnön ymmärtämisessä):\n" + ctx;
    }

    private void refreshStatus() {
        String base = base();
        String token = token();
        if (base.isEmpty() || token.isEmpty()) {
            connectionStatus.setText("Ei yhteyttä — asetukset puuttuvat");
            return;
        }
        connectionStatus.setText("Yhdistetään…");
        new Thread(() -> {
            try {
                JSONObject s = Api.getStatus(base, token);
                boolean enabled = s.optBoolean("enabled");
                boolean openai = s.optBoolean("openai_configured");
                String active = s.optJSONObject("active_job") == null ? "" : " • työ kesken";
                String text = "Online • OpenAI " + (openai ? "valmis" : "puuttuu") + active;
                runOnUiThread(() -> {
                    connectionStatus.setText(text);
                    connectionStatus.setTextColor(Color.rgb(98, 210, 140));
                    suppressAutopilotToggle = true;
                    autopilotSwitch.setChecked(enabled);
                    suppressAutopilotToggle = false;
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    connectionStatus.setText("Offline • " + friendly(e));
                    connectionStatus.setTextColor(Color.rgb(231, 116, 105));
                });
            }
        }).start();
    }

    private void setAutopilotRemote(boolean enabled) {
        new Thread(() -> {
            try {
                Api.setAutopilot(base(), token(), enabled);
                runOnUiThread(() -> connectionStatus.setText(enabled ? "Autopilot päällä" : "Autopilot pois päältä"));
                refreshStatus();
            } catch (Exception e) {
                runOnUiThread(() -> {
                    Toast.makeText(this, "Autopilot-kytkentä epäonnistui: " + friendly(e), Toast.LENGTH_LONG).show();
                    refreshStatus();
                });
            }
        }).start();
    }

    private void showServerHistory() {
        if (base().isEmpty() || token().isEmpty()) {
            Toast.makeText(this, "Yhteysasetukset puuttuvat", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Haetaan historia…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                JSONArray jobs = Api.getJobs(base(), token(), 30);
                StringBuilder text = new StringBuilder();
                for (int i = 0; i < jobs.length(); i++) {
                    JSONObject j = jobs.getJSONObject(i);
                    String instruction = j.optString("instruction").replaceAll("\\s+", " ").trim();
                    int context = instruction.indexOf("Keskustelukonteksti aiemmista viesteistä");
                    if (context >= 0) instruction = instruction.substring(0, context).trim();
                    if (instruction.length() > 130) instruction = instruction.substring(0, 127) + "…";
                    text.append(j.optString("created_at", ""))
                            .append("  [").append(j.optString("status", "?").toUpperCase(Locale.ROOT)).append("]\n")
                            .append(instruction).append("\n");
                    String result = j.optString("result").trim();
                    String error = j.optString("error").trim();
                    if (!result.isEmpty()) text.append("→ ").append(result.length() > 200 ? result.substring(0, 197) + "…" : result).append("\n");
                    if (!error.isEmpty()) text.append("! ").append(error).append("\n");
                    text.append("\n");
                }
                String out = text.length() == 0 ? "Ei vielä tehtäviä." : text.toString();
                runOnUiThread(() -> new AlertDialog.Builder(this)
                        .setTitle("Raspberryn historia")
                        .setMessage(out)
                        .setPositiveButton("Sulje", null)
                        .show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Historian haku epäonnistui: " + friendly(e), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void showSettings() {
        chatScreen.setVisibility(View.GONE);
        ScrollView settingsScroll = (ScrollView) settingsPanel.getTag();
        settingsScroll.setVisibility(View.VISIBLE);
        baseInput.setText(prefs.getString(KEY_BASE, ""));
        tokenInput.setText(prefs.getString(KEY_TOKEN, ""));
        monitorSwitch.setChecked(prefs.getBoolean(KEY_MONITOR, true));
    }

    private void showChat() {
        ScrollView settingsScroll = (ScrollView) settingsPanel.getTag();
        settingsScroll.setVisibility(View.GONE);
        chatScreen.setVisibility(View.VISIBLE);
        scrollToBottom();
    }

    private void saveAndConnect() {
        try {
            String base = Api.normalizeBaseUrl(baseInput.getText().toString());
            String token = tokenInput.getText().toString().trim();
            if (token.isEmpty()) throw new IllegalArgumentException("API-token puuttuu");
            prefs.edit().putString(KEY_BASE, base).putString(KEY_TOKEN, token)
                    .putBoolean(KEY_MONITOR, monitorSwitch.isChecked()).apply();
            if (monitorSwitch.isChecked()) startMonitor(); else stopService(new Intent(this, ApprovalMonitorService.class));
            showChat();
            refreshStatus();
        } catch (Exception e) {
            Toast.makeText(this, friendly(e), Toast.LENGTH_LONG).show();
        }
    }

    private void testConnection() {
        settingsStatus.setText("Testataan yhteyttä…");
        new Thread(() -> {
            try {
                String base = Api.normalizeBaseUrl(baseInput.getText().toString());
                String token = tokenInput.getText().toString().trim();
                JSONObject s = Api.getStatus(base, token);
                runOnUiThread(() -> settingsStatus.setText("Yhteys OK — Autopilot " + (s.optBoolean("enabled") ? "päällä" : "pois") + ", OpenAI " + (s.optBoolean("openai_configured") ? "valmis" : "puuttuu") + ", versio " + s.optString("version", "?")));
            } catch (Exception e) {
                runOnUiThread(() -> settingsStatus.setText("Yhteys epäonnistui: " + friendly(e)));
            }
        }).start();
    }

    private String base() { return prefs.getString(KEY_BASE, ""); }
    private String token() { return prefs.getString(KEY_TOKEN, ""); }

    private void loadConversation() {
        conversation.clear();
        try {
            JSONArray a = new JSONArray(prefs.getString(KEY_CHAT, "[]"));
            int start = Math.max(0, a.length() - 60);
            for (int i = start; i < a.length(); i++) conversation.add(a.getJSONObject(i));
        } catch (Exception ignored) {}
    }

    private synchronized void recordMessage(String role, String text) {
        try {
            conversation.add(new JSONObject().put("role", role).put("text", text));
            while (conversation.size() > 60) conversation.remove(0);
            JSONArray a = new JSONArray();
            for (JSONObject m : conversation) a.put(m);
            prefs.edit().putString(KEY_CHAT, a.toString()).apply();
        } catch (Exception ignored) {}
    }

    private void clearConversation() {
        conversation.clear();
        prefs.edit().remove(KEY_CHAT).apply();
        chatMessages.removeAllViews();
        addBubble("Chat tyhjennetty. Raspberryn varsinainen työ- ja tapahtumahistoria säilyi.", false, false);
        showChat();
    }

    private void scrollToBottom() {
        if (chatScroll != null) chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void startMonitorIfEnabled() {
        if (prefs.getBoolean(KEY_MONITOR, true)) startMonitor();
    }

    private void startMonitor() {
        Intent i = new Intent(this, ApprovalMonitorService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7001);
        }
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private String friendly(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isBlank()) return e.getClass().getSimpleName();
        return m;
    }
}
