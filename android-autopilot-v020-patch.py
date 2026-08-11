from pathlib import Path

root = Path('android-autopilot')
p = root / 'app/src/main/java/fi/mika/raspberryautopilot/MainActivity.java'
s = p.read_text(encoding='utf-8')
s = s.replace('    private EditText tokenInput;\n', '    private EditText tokenInput;\n    private EditText geminiInput;\n')
needle = '''        tokenInput = edit("Autopilot API-token");\n        tokenInput.setText(prefs.getString(KEY_TOKEN, ""));\n        settingsPanel.addView(tokenInput);\n\n        monitorSwitch = new Switch(this);'''
insert = '''        tokenInput = edit("Autopilot API-token");\n        tokenInput.setText(prefs.getString(KEY_TOKEN, ""));\n        settingsPanel.addView(tokenInput);\n\n        TextView aiHeading = new TextView(this);\n        aiHeading.setText("Gemini Free Tier");\n        aiHeading.setTextColor(Color.WHITE);\n        aiHeading.setTextSize(18f);\n        aiHeading.setTypeface(null, android.graphics.Typeface.BOLD);\n        aiHeading.setPadding(0, dp(18), 0, dp(3));\n        settingsPanel.addView(aiHeading);\n\n        TextView aiHelp = new TextView(this);\n        aiHelp.setText("Syötä ilmainen Gemini API -avain kerran. Avain lähetetään ja tallennetaan vain Raspberryyn, ei tähän puhelimeen.");\n        aiHelp.setTextColor(Color.LTGRAY);\n        aiHelp.setTextSize(14f);\n        aiHelp.setPadding(0, 0, 0, dp(5));\n        settingsPanel.addView(aiHelp);\n\n        geminiInput = edit("Gemini API -avain (syötä kerran)");\n        geminiInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);\n        settingsPanel.addView(geminiInput);\n\n        monitorSwitch = new Switch(this);'''
if needle not in s:
    raise SystemExit('settings insertion point missing')
s = s.replace(needle, insert)
old = '''                boolean enabled = s.optBoolean("enabled");\n                boolean openai = s.optBoolean("openai_configured");\n                String active = s.optJSONObject("active_job") == null ? "" : " • työ kesken";\n                String text = "Online • OpenAI " + (openai ? "valmis" : "puuttuu") + active;'''
new = '''                boolean enabled = s.optBoolean("enabled");\n                boolean aiReady = s.has("ai_configured") ? s.optBoolean("ai_configured") : s.optBoolean("gemini_configured");\n                String provider = s.optString("ai_provider", "gemini");\n                String active = s.optJSONObject("active_job") == null ? "" : " • työ kesken";\n                String text = "Online • " + ("gemini".equalsIgnoreCase(provider) ? "Gemini " : provider + " ") + (aiReady ? "valmis" : "puuttuu") + active;'''
if old not in s:
    raise SystemExit('status replacement point missing')
s = s.replace(old, new)
s = s.replace('''        tokenInput.setText(prefs.getString(KEY_TOKEN, ""));\n        monitorSwitch.setChecked(prefs.getBoolean(KEY_MONITOR, true));''', '''        tokenInput.setText(prefs.getString(KEY_TOKEN, ""));\n        geminiInput.setText("");\n        monitorSwitch.setChecked(prefs.getBoolean(KEY_MONITOR, true));''')
start = s.index('    private void saveAndConnect() {')
end = s.index('    private void testConnection() {', start)
new_method = '''    private void saveAndConnect() {\n        try {\n            String base = Api.normalizeBaseUrl(baseInput.getText().toString());\n            String token = tokenInput.getText().toString().trim();\n            String geminiKey = geminiInput.getText().toString().trim();\n            if (token.isEmpty()) throw new IllegalArgumentException("API-token puuttuu");\n            prefs.edit().putString(KEY_BASE, base).putString(KEY_TOKEN, token)\n                    .putBoolean(KEY_MONITOR, monitorSwitch.isChecked()).apply();\n            settingsStatus.setText(geminiKey.isEmpty() ? "Tallennetaan yhteys…" : "Tallennetaan yhteys ja Gemini-avain Raspberryyn…");\n            new Thread(() -> {\n                try {\n                    if (!geminiKey.isEmpty()) Api.configureAi(base, token, geminiKey, "gemini-3.5-flash");\n                    JSONObject status = Api.getStatus(base, token);\n                    runOnUiThread(() -> {\n                        geminiInput.setText("");\n                        if (monitorSwitch.isChecked()) startMonitor(); else stopService(new Intent(this, ApprovalMonitorService.class));\n                        showChat();\n                        refreshStatus();\n                        if (!status.optBoolean("ai_configured", status.optBoolean("gemini_configured"))) {\n                            Toast.makeText(this, "Yhteys toimii, mutta Gemini-avain puuttuu vielä", Toast.LENGTH_LONG).show();\n                        }\n                    });\n                } catch (Exception e) {\n                    runOnUiThread(() -> settingsStatus.setText("Tallennus epäonnistui: " + friendly(e)));\n                }\n            }).start();\n        } catch (Exception e) {\n            Toast.makeText(this, friendly(e), Toast.LENGTH_LONG).show();\n        }\n    }\n\n'''
s = s[:start] + new_method + s[end:]
s = s.replace('runOnUiThread(() -> settingsStatus.setText("Yhteys OK — Autopilot " + (s.optBoolean("enabled") ? "päällä" : "pois") + ", OpenAI " + (s.optBoolean("openai_configured") ? "valmis" : "puuttuu") + ", versio " + s.optString("version", "?")));', 'runOnUiThread(() -> settingsStatus.setText("Yhteys OK — Autopilot " + (s.optBoolean("enabled") ? "päällä" : "pois") + ", Gemini " + (s.optBoolean("ai_configured", s.optBoolean("gemini_configured")) ? "valmis" : "puuttuu") + ", versio " + s.optString("version", "?")));')
p.write_text(s, encoding='utf-8')

p = root / 'app/src/main/java/fi/mika/raspberryautopilot/Api.java'
s = p.read_text(encoding='utf-8')
s = s.replace('URLEncoder.encode(id, StandardCharsets.UTF_8)', 'URLEncoder.encode(id, "UTF-8")')
needle = '''    static void setAutopilot(String base, String token, boolean enabled) throws Exception {\n        JSONObject body = new JSONObject().put("enabled", enabled);\n        request("POST", base + "/api/v1/autopilot", token, body.toString());\n    }\n\n'''
insert = needle + '''    static JSONObject configureAi(String base, String token, String apiKey, String model) throws Exception {\n        JSONObject body = new JSONObject();\n        if (apiKey != null && !apiKey.trim().isEmpty()) body.put("api_key", apiKey.trim());\n        if (model != null && !model.trim().isEmpty()) body.put("model", model.trim());\n        return new JSONObject(request("POST", base + "/api/v1/ai", token, body.toString()));\n    }\n\n'''
if needle not in s:
    raise SystemExit('api insertion point missing')
s = s.replace(needle, insert)
p.write_text(s, encoding='utf-8')

p = root / 'app/build.gradle'
s = p.read_text(encoding='utf-8').replace('versionCode 2', 'versionCode 3').replace("versionName '0.1.1'", "versionName '0.2.0'")
p.write_text(s, encoding='utf-8')
