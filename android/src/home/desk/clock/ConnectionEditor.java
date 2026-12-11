package home.desk.clock;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

final class ConnectionEditor implements AutoCloseable {
    private final Panel panel;
    private final Desk.Node node;
    private EditText address, port, key, cloud;
    private TextView detail;
    private AlertDialog dialog;
    private T3Authorization authorization;

    ConnectionEditor(Panel panel, Desk.Node node) {
        this.panel = panel;
        this.node = node;
    }

    void show() {
        LinearLayout page = panel.col();
        panel.pad(page, 20, 10);
        if (node != null) {
            page.addView(panel.text(panel.lang("状态服务地址","Status service addresses"),17,Panel.INK));
            page.addView(panel.text(panel.lang("每行填一个地址，所有地址须指向这台电脑。","Enter one address per line. All addresses must reach this computer."),14,Panel.MUTED));
            address = input(page,panel.lang("局域网或 Tailscale 地址","LAN or Tailscale address"),
                    String.join("\n",node.connections.direct.hosts),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            address.setMaxLines(4);
            port = input(page,panel.lang("端口","Port"),Integer.toString(node.connections.direct.port),InputType.TYPE_CLASS_NUMBER);
            key = input(page,node.connections.direct.key.isEmpty()?panel.lang("设备令牌","Device token"):
                    panel.lang("设备令牌（留空沿用原令牌）","Device token (blank keeps current token)"),"",
                    InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        page.addView(panel.text("T3 Connect",17,Panel.INK));
        page.addView(panel.text(panel.lang("在电脑的 T3 Code「共享与访问」中复制 MCP URL。授权时选「只读」。",
                "Copy the MCP URL from Sharing & access in T3 Code. Choose Read only when asked."),14,Panel.MUTED));
        URI saved = node == null ? null : node.connections.cloudUrl;
        cloud = input(page,"https://…/mcp",saved == null ? "" : saved.toASCIIString(),
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        detail = panel.text("",14,Panel.AMBER);
        page.addView(detail,-1,-2);
        ScrollView scroll = new ScrollView(panel);
        scroll.addView(page);
        AlertDialog.Builder builder = new AlertDialog.Builder(panel)
                .setTitle(node == null ? panel.lang("用 T3 Connect 连接","Connect via T3 Connect") :
                        panel.lang("连接设置 · ","Connection · ")+node.name)
                .setView(scroll).setNegativeButton(panel.lang("取消","Cancel"),null)
                .setPositiveButton(node == null ? panel.lang("授权","Authorize") : panel.lang("保存","Save"),null);
        if (saved != null) builder.setNeutralButton(panel.lang("重新授权","Reauthorize"),null);
        dialog = builder.create();
        dialog.setOnDismissListener(ignored -> close());
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> save(false));
        if (saved != null) {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> save(true));
            if (node.connections.grant == null || System.currentTimeMillis() >= node.connections.grant.expiresAt)
                detail.setText(panel.lang("云连接需要重新授权。","T3 Connect needs authorization."));
        }
    }

    private EditText input(LinearLayout page, String hint, String value, int type) {
        EditText field = new EditText(panel);
        field.setInputType(type);
        field.setTextSize(15);
        field.setTextColor(Panel.INK);
        field.setHintTextColor(Panel.MUTED);
        field.setHint(hint);
        field.setText(value);
        page.addView(field,-1,-2);
        return field;
    }

    private void save(boolean reauthorize) {
        if (authorization != null) return;
        ConnectionSettings.Direct direct;
        URI cloudUrl;
        try {
            if (node == null) direct = new ConnectionSettings.Direct(Collections.emptyList(),13774,"");
            else {
                String token = key.getText().toString();
                if (token.isEmpty()) token = node.connections.direct.key;
                direct = new ConnectionSettings.Direct(Arrays.asList(address.getText().toString().split("\\R")),
                        Integer.parseInt(port.getText().toString()),token);
            }
            String url = cloud.getText().toString().trim();
            cloudUrl = url.isEmpty() ? null : T3Connect.endpoint(url);
            if (direct.hosts.isEmpty() && cloudUrl == null)
                throw new IOException("Missing address");
        } catch (IOException | NumberFormatException invalid) {
            detail.setText(panel.lang("请检查地址、端口、令牌或 HTTPS MCP URL。","Check the addresses, port, token or HTTPS MCP URL."));
            return;
        }
        boolean unchanged = cloudUrl != null && node != null && cloudUrl.equals(node.connections.cloudUrl);
        if (cloudUrl == null || (unchanged && !reauthorize)) {
            saveConfig(direct,cloudUrl,cloudUrl == null ? null : node.connections.grant);
            return;
        }
        authorize(direct,cloudUrl);
    }

    private void authorize(ConnectionSettings.Direct direct, URI url) {
        detail.setText(panel.lang("正在打开 T3 Code 授权…","Opening T3 Code authorization…"));
        enableInputs(false);
        T3Authorization attempt = new T3Authorization();
        authorization = attempt;
        panel.workers.execute(() -> {
            try (T3Authorization ignored = attempt) {
                T3Connect.Grant grant = attempt.signIn(url, browserUrl -> panel.main.post(() -> {
                    if (authorization != attempt) return;
                    try {
                        panel.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(browserUrl.toASCIIString())));
                        detail.setText(panel.lang("请在浏览器授权后返回 PixelDesk。","Approve in your browser, then return to PixelDesk."));
                    } catch (android.content.ActivityNotFoundException error) {
                        attempt.close();
                        failed(attempt,panel.lang("找不到可以打开授权页面的浏览器。","No browser can open the authorization page."));
                    }
                }));
                panel.main.post(() -> {
                    if (authorization != attempt) return;
                    authorization = null;
                    enableInputs(true);
                    saveConfig(direct,url,grant);
                });
            } catch (Exception error) {
                panel.main.post(() -> failed(attempt,authorizationProblem(error)));
            }
        });
    }

    private String authorizationProblem(Exception error) {
        StatusRoute.Problem problem = StatusRoute.problem(error);
        if (problem == StatusRoute.Problem.AUTHORIZATION)
            return panel.lang("授权未完成。请在 T3 Code 选择「只读」后再试。","Authorization incomplete. Choose Read only in T3 Code and try again.");
        if (problem == StatusRoute.Problem.TIMEOUT)
            return panel.lang("等待授权或连接超时，请重试。","Authorization or connection timed out. Try again.");
        return panel.lang("无法读取 T3 任务。请检查 MCP URL 和电脑上的 T3 Connect 是否在线。",
                "Could not read T3 tasks. Check the MCP URL and T3 Connect on the host.");
    }

    private void failed(T3Authorization attempt,String message) {
        if (authorization != attempt) return;
        authorization = null;
        enableInputs(true);
        detail.setText(message);
    }

    private void enableInputs(boolean enabled) {
        for (EditText field : new EditText[]{address,port,key,cloud}) if (field != null) field.setEnabled(enabled);
        for (int which : new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEUTRAL}) {
            Button button=dialog.getButton(which);
            if (button != null) button.setEnabled(enabled);
        }
    }

    private void saveConfig(ConnectionSettings.Direct direct, URI url, T3Connect.Grant grant) {
        try {
            SharedPreferences prefs = panel.getSharedPreferences("Panel",0);
            if (node == null) {
                String id = UUID.randomUUID().toString();
                ConnectionSettings.save(prefs,"node."+id+".",direct,url,grant);
                panel.saveFirstNode(new JSONObject().put("id",id).put("name","T3 Code").put("skin","laptop"));
            } else {
                ConnectionSettings.save(prefs,node.prefix,direct,url,grant);
            }
            dialog.dismiss();
            panel.recreate();
        } catch (Exception error) {
            detail.setText(panel.lang("无法保存连接设置。","Could not save the connection."));
        }
    }

    @Override public void close() {
        if (authorization != null) {
            authorization.close();
            authorization = null;
        }
        if (panel.connectionEditor == this) panel.connectionEditor = null;
    }
}
