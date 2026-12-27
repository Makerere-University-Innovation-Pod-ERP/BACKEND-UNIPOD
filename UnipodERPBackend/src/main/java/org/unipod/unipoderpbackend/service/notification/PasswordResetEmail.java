package org.unipod.unipoderpbackend.service.notification;

/**
 * The HTML of the "your reset code" email. Email clients are stuck in 2005, so this is nested tables with
 * inline styles and no images, scripts or web fonts: it looks the same in Gmail, Outlook and phones.
 * Makerere green and gold; every digit sits on its own tile.
 */
public final class PasswordResetEmail {
    private static final String GREEN = "#0f5132";
    private static final String DEEP = "#0a3622";
    private static final String GOLD = "#e0a800";
    private static final String CREAM = "#fbf7ee";
    private static final String INK = "#1d2b24";
    private static final String SOFT = "#5d6b64";

    private PasswordResetEmail() {
    }

    /** @param code six digits, exactly as typed on the sign-in page */
    public static String html(String code, int minutes) {
        if (code == null || !code.matches("\\d{6}")) {
            throw new IllegalArgumentException("A six-digit code is required.");
        }
        StringBuilder tiles = new StringBuilder();
        for (char digit : code.toCharArray()) {
            tiles.append("<td style=\"padding:0 4px;\"><table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\"><tr>")
                    .append("<td align=\"center\" width=\"46\" height=\"58\" style=\"width:46px;height:58px;background:#ffffff;")
                    .append("border:2px solid ").append(GOLD).append(";border-radius:12px;")
                    .append("font:700 30px/58px Georgia,'Times New Roman',serif;color:").append(DEEP).append(";\">")
                    .append(digit).append("</td></tr></table></td>");
        }
        return """
                <!doctype html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="color-scheme" content="light">
                <title>Your UNIPOD reset code</title>
                </head>
                <body style="margin:0;padding:0;background:%1$s;">
                <div style="display:none;max-height:0;overflow:hidden;opacity:0;">Your code is %5$s. It works once and expires in %6$d minutes.</div>
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:%1$s;">
                <tr><td align="center" style="padding:32px 14px;">

                <table role="presentation" width="560" cellpadding="0" cellspacing="0" style="width:100%%;max-width:560px;border-radius:24px;overflow:hidden;background:#ffffff;box-shadow:0 18px 50px rgba(10,54,34,.18);">

                <!-- header -->
                <tr><td align="center" bgcolor="%2$s" style="background:%2$s;background-image:linear-gradient(135deg,%3$s 0%%,%2$s 55%%,#14733f 100%%);padding:40px 32px 34px;">
                  <table role="presentation" cellpadding="0" cellspacing="0"><tr>
                    <td align="center" width="64" height="64" style="width:64px;height:64px;border-radius:32px;border:2px solid %4$s;background:rgba(255,255,255,.08);font:700 30px/64px Georgia,serif;color:%4$s;">U</td>
                  </tr></table>
                  <p style="margin:18px 0 0;font:600 12px/1 Arial,Helvetica,sans-serif;letter-spacing:4px;color:%4$s;">&#10022;&nbsp; M U T I C &nbsp;E R P &nbsp;&#10022;</p>
                  <h1 style="margin:14px 0 0;font:400 32px/1.2 Georgia,'Times New Roman',serif;color:#ffffff;">Let&rsquo;s get you<br>back in.</h1>
                  <p style="margin:12px 0 0;font:15px/1.5 Arial,Helvetica,sans-serif;color:#cfe6d8;">Makerere University Innovation Pod</p>
                </td></tr>

                <!-- gold ribbon -->
                <tr><td height="5" style="height:5px;line-height:5px;font-size:0;background:%4$s;background-image:linear-gradient(90deg,%4$s,#f3d36b,%4$s);">&nbsp;</td></tr>

                <!-- body -->
                <tr><td style="padding:38px 36px 8px;background:#ffffff;">
                  <p style="margin:0;font:400 16px/1.7 Arial,Helvetica,sans-serif;color:%7$s;">Someone asked to reset the password for your account. If that was you, here is your one-time code:</p>
                </td></tr>

                <tr><td align="center" style="padding:26px 20px 6px;background:#ffffff;">
                  <table role="presentation" cellpadding="0" cellspacing="0" style="background:%1$s;border-radius:20px;border:1px dashed %4$s;"><tr><td style="padding:22px 18px;">
                    <table role="presentation" cellpadding="0" cellspacing="0"><tr>%8$s</tr></table>
                  </td></tr></table>
                </td></tr>

                <tr><td align="center" style="padding:14px 36px 4px;background:#ffffff;">
                  <p style="margin:0;font:600 13px/1.6 Arial,Helvetica,sans-serif;color:%2$s;">&#9201;&nbsp; Expires in %6$d minutes &nbsp;&#9670;&nbsp; Works once</p>
                </td></tr>

                <tr><td style="padding:26px 36px 10px;background:#ffffff;">
                  <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#f3f8f5;border-radius:14px;"><tr><td style="padding:16px 18px;font:14px/1.7 Arial,Helvetica,sans-serif;color:%7$s;">
                    <b style="color:%2$s;">What to do next</b><br>
                    1&nbsp;&nbsp;Go back to the UNIPOD sign-in page.<br>
                    2&nbsp;&nbsp;Choose <i>Forgot password?</i> and enter this code.<br>
                    3&nbsp;&nbsp;Pick a new password of at least 12 characters.
                  </td></tr></table>
                </td></tr>

                <tr><td style="padding:12px 36px 36px;background:#ffffff;">
                  <p style="margin:0;font:13px/1.7 Arial,Helvetica,sans-serif;color:%9$s;">&#128274;&nbsp; <b>Didn&rsquo;t ask for this?</b> Ignore this email. Your password has not changed, and nobody can use the code without access to your inbox. We will never ask you for this code by phone or chat.</p>
                </td></tr>

                <!-- footer -->
                <tr><td align="center" bgcolor="%3$s" style="background:%3$s;padding:22px 24px;">
                  <p style="margin:0;font:12px/1.7 Arial,Helvetica,sans-serif;color:#9fc4b0;">Makerere University Innovation Pod &nbsp;&#183;&nbsp; Kampala, Uganda<br><span style="color:%4$s;">&#10022;&nbsp;&#10022;&nbsp;&#10022;</span></p>
                </td></tr>

                </table>
                </td></tr>
                </table>
                </body>
                </html>
                """.formatted(CREAM, GREEN, DEEP, GOLD, code, minutes, INK, tiles, SOFT);
    }
}
