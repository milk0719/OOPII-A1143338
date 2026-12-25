import java.awt.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.swing.*;

public class a1143338Client {

    static final int PORT = 5000;
    static final String FONT = "微軟正黑體";

    final JFrame frm = new JFrame("骰子模擬器");
    final JLabel stats = new JLabel("投擲次數：0　累計總分：0　平均點數：0.00", SwingConstants.CENTER);
    final JPanel table = new JPanel(new GridLayout(0, 3, 10, 10));
    final JLabel winner = new JLabel("等待玩家加入", SwingConstants.CENTER);
    final JButton rollBtn = new JButton("擲骰子");
    final JButton rankBtn = new JButton("排行榜");
    final JTextArea chatArea = new JTextArea();
    final JTextField chatInput = new JTextField();
    final JButton sendBtn = new JButton("送出");
    final LinkedHashMap<String, Die> dice = new LinkedHashMap<>();
    final javax.swing.Timer anim = new javax.swing.Timer(80, e -> spin());
    javax.swing.Timer revealTimer;
    String pendingResult; // 動畫結束前暫存的結果
    String pendingStats;
    boolean roundOver = false;
    String myName;
    PrintWriter out;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new a1143338Client().start());
    }

    void start() {
        String host = JOptionPane.showInputDialog(null, "伺服器位址：", "localhost");
        if (host == null) return;
        String name = JOptionPane.showInputDialog(null, "你的名稱（10 字以內）：");
        if (name == null) return;
        myName = name.trim();

        BufferedReader in;
        try {
            Socket socket = new Socket();
            socket.connect(new InetSocketAddress(host.trim(), PORT), 5000); // 最多等 5 秒
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
            out.println("JOIN\t" + myName);
            String reply = in.readLine();
            if (reply == null || !reply.equals("OK")) {
                JOptionPane.showMessageDialog(null,
                        reply == null ? "伺服器沒有回應" : reply.substring(4));
                socket.close();
                start(); // 名稱不合或房間已滿時，可以重新輸入（按取消離開）
                return;
            }
        } catch (IOException e) {
            JOptionPane.showMessageDialog(null, "無法連線，請確認伺服器已啟動：" + e.getMessage());
            return;
        }

        buildWindow();
        new Thread(() -> {
            try {
                String line;
                while ((line = in.readLine()) != null) {
                    String msg = line;
                    SwingUtilities.invokeLater(() -> receive(msg));
                }
            } catch (IOException ignored) {
            }
            SwingUtilities.invokeLater(() -> {
                anim.stop();
                if (revealTimer != null) revealTimer.stop();
                pendingResult = null;
                rollBtn.setEnabled(false);
                rankBtn.setEnabled(false);
                chatInput.setEnabled(false);
                sendBtn.setEnabled(false);
                showWinner("與伺服器的連線已中斷");
            });
        }).start();
    }

    void buildWindow() {
        stats.setFont(new Font(FONT, Font.PLAIN, 18));
        winner.setFont(new Font(FONT, Font.BOLD, 28));
        rollBtn.setFont(new Font(FONT, Font.PLAIN, 32));
        rankBtn.setFont(new Font(FONT, Font.PLAIN, 32));

        // 中央：上面是骰子，勝利者顯示在骰子下方
        JPanel center = new JPanel(new BorderLayout(10, 10));
        center.add(table, BorderLayout.CENTER);
        center.add(winner, BorderLayout.SOUTH);

        JPanel buttons = new JPanel(new GridLayout(1, 2, 10, 0));
        buttons.add(rollBtn);
        buttons.add(rankBtn);

        JPanel pne = new JPanel(new BorderLayout(10, 10));
        pne.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        pne.add(stats, BorderLayout.NORTH);
        pne.add(center, BorderLayout.CENTER);
        pne.add(buttons, BorderLayout.SOUTH);

        rollBtn.addActionListener(e -> {
            rollBtn.setEnabled(false);
            out.println("ROLL");
        });
        rankBtn.addActionListener(e -> out.println("RANK"));

        // 右側：聊天室
        chatArea.setEditable(false);
        chatArea.setLineWrap(true);
        chatArea.setFont(new Font(FONT, Font.PLAIN, 16));
        chatInput.setFont(new Font(FONT, Font.PLAIN, 16));
        sendBtn.setFont(new Font(FONT, Font.PLAIN, 16));

        JPanel inputRow = new JPanel(new BorderLayout(5, 0));
        inputRow.add(chatInput, BorderLayout.CENTER);
        inputRow.add(sendBtn, BorderLayout.EAST);

        JPanel chat = new JPanel(new BorderLayout(0, 5));
        chat.setBorder(BorderFactory.createTitledBorder(null, "聊天室",
                javax.swing.border.TitledBorder.LEFT, javax.swing.border.TitledBorder.TOP,
                new Font(FONT, Font.BOLD, 16)));
        chat.setPreferredSize(new Dimension(260, 0));
        chat.add(new JScrollPane(chatArea), BorderLayout.CENTER);
        chat.add(inputRow, BorderLayout.SOUTH);
        pne.add(chat, BorderLayout.EAST);

        chatInput.addActionListener(e -> say()); // 按 Enter 送出
        sendBtn.addActionListener(e -> say());

        frm.add(pne);
        frm.setTitle("骰子模擬器 - " + myName);
        frm.setSize(980, 560);
        frm.setMinimumSize(new Dimension(820, 480));
        frm.setLocationRelativeTo(null);
        frm.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frm.setVisible(true);
    }

    void receive(String msg) {
        String[] part = msg.split("\t", -1);
        // 若上一局動畫還沒結束就收到新一局訊息，先直接公布結果
        if ((part[0].equals("ROLLED") || part[0].equals("PLAYERS")) && pendingResult != null) reveal();

        switch (part[0]) {
            case "PLAYERS":
                dice.clear();
                table.removeAll();
                for (int i = 1; i < part.length; i++) {
                    Die die = new Die(part[i]);
                    dice.put(part[i], die);
                    table.add(die);
                }
                table.revalidate();
                table.repaint();
                anim.stop();
                roundOver = false;
                rollBtn.setEnabled(dice.size() >= 2);
                winner.setForeground(Color.BLACK);
                showWinner(dice.size() >= 2 ? "請擲骰子" : "等待其他玩家加入");
                break;
            case "ROLLED":
                if (roundOver) { // 新的一局，清掉上一局的點數
                    for (Die d : dice.values()) d.reset();
                    roundOver = false;
                    rollBtn.setEnabled(true);
                }
                Die die = dice.get(part[1]);
                if (die != null) die.rolling = true;
                if (part[1].equals(myName)) rollBtn.setEnabled(false);
                winner.setForeground(Color.BLACK);
                showWinner("本局進行中");
                anim.start();
                break;
            case "RESULT":
                pendingResult = msg;
                rollBtn.setEnabled(false);
                rankBtn.setEnabled(false); // 開獎前不可查看排行榜
                showWinner("開獎中...");
                anim.start();
                revealTimer = new javax.swing.Timer(1500, e -> reveal());
                revealTimer.setRepeats(false);
                revealTimer.start();
                break;
            case "STATS":
                pendingStats = "投擲次數：" + part[1] + "　累計總分：" + part[2] + "　平均點數：" + part[3];
                break;
            case "RANK":
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i < part.length; i++) {
                    String[] r = part[i].split(":");
                    sb.append("第 ").append(i).append(" 名　").append(r[0])
                      .append("　").append(r[1]).append(" 勝\n");
                }
                JOptionPane.showMessageDialog(frm, sb.toString(), "排行榜（前三名）",
                        JOptionPane.INFORMATION_MESSAGE);
                break;
            case "SAY":
                chatArea.append(part[1] + "：" + part[2] + "\n");
                chatArea.setCaretPosition(chatArea.getDocument().getLength()); // 捲到最新訊息
                break;
            case "ERR":
                JOptionPane.showMessageDialog(frm, part[1]);
                rollBtn.setEnabled(dice.size() >= 2);
                break;
        }
    }

    void showWinner(String text) {
        int size = 28;
        Font font = new Font(FONT, Font.BOLD, size);
        while (size > 12 && table.getWidth() > 0
                && winner.getFontMetrics(font).stringWidth(text) > table.getWidth()) {
            font = new Font(FONT, Font.BOLD, --size);
        }
        winner.setFont(font);
        winner.setText(text);
    }

    void say() {
        String text = chatInput.getText().trim();
        if (text.isEmpty()) return;
        if (text.length() > 100) {
            JOptionPane.showMessageDialog(frm, "訊息最多 100 個字，請縮短後再送出");
            return; // 保留輸入內容讓玩家修改
        }
        out.println("SAY " + text);
        chatInput.setText("");
        chatInput.requestFocusInWindow();
    }

    void spin() {
        for (Die d : dice.values()) d.tumble();
    }

    void reveal() {
        if (pendingResult == null) return;
        revealTimer.stop();
        anim.stop();
        String[] part = pendingResult.split("\t", -1);
        pendingResult = null;
        for (String item : part[1].split(",")) {
            String[] kv = item.split(":");
            Die d = dice.get(kv[0]);
            if (d != null) d.show(Integer.parseInt(kv[1]), Integer.parseInt(kv[2]));
        }
        if (part[2].isEmpty()) {
            winner.setForeground(Color.DARK_GRAY);
            showWinner("本局平手");
        } else {
            winner.setForeground(new Color(200, 90, 0));
            showWinner("勝利者：" + part[2].replace(",", "、"));
            for (String w : part[2].split(",")) {
                if (dice.containsKey(w)) dice.get(w).highlight();
            }
        }
        if (pendingStats != null) stats.setText(pendingStats);
        roundOver = true;
        rollBtn.setEnabled(true);
        rankBtn.setEnabled(true);
    }

    // 用 Graphics2D 畫出的骰子
    static class Die extends JPanel {
        final String name;
        final Random rand = new Random();
        final int[] value = new int[2]; // 兩顆骰子，0 代表尚未擲出
        final double[] angle = new double[2];
        boolean rolling = false;
        boolean won = false;

        Die(String name) { this.name = name; }

        void tumble() {
            if (!rolling) return;
            for (int i = 0; i < 2; i++) {
                value[i] = rand.nextInt(6) + 1;
                angle[i] = rand.nextDouble() * Math.PI * 2;
            }
            repaint();
        }

        void show(int a, int b) {
            value[0] = a;
            value[1] = b;
            angle[0] = angle[1] = 0;
            rolling = false;
            repaint();
        }

        void reset() {
            won = false;
            show(0, 0);
        }

        void highlight() { won = true; repaint(); }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            g2.setFont(new Font(FONT, Font.BOLD, 18));
            String text = name;
            if (!rolling && value[0] > 0) text += "：" + (value[0] + value[1]) + " 點";
            for (int s = 17; s >= 10 && g2.getFontMetrics().stringWidth(text) > getWidth() - 4; s--) {
                g2.setFont(new Font(FONT, Font.BOLD, s)); // 名稱太長時縮小，避免超出格子
            }
            g2.drawString(text, (getWidth() - g2.getFontMetrics().stringWidth(text)) / 2, getHeight() - 8);

            // 每顆骰子各占一半寬度，預留旋轉空間
            int size = Math.max(20, (int) (Math.min(getWidth() / 2, getHeight() - 30) * 0.68));
            for (int i = 0; i < 2; i++) {
                Graphics2D d = (Graphics2D) g2.create();
                d.translate(getWidth() * (2 * i + 1) / 4, (getHeight() - 30) / 2);
                d.rotate(angle[i]);
                drawDie(d, value[i], size);
                d.dispose();
            }
            g2.dispose();
        }

        void drawDie(Graphics2D g2, int v, int size) {
            int h = size / 2;
            g2.setColor(won ? new Color(255, 230, 140) : Color.WHITE);
            g2.fillRoundRect(-h, -h, size, size, size / 4, size / 4);
            g2.setColor(Color.DARK_GRAY);
            g2.setStroke(new BasicStroke(3));
            g2.drawRoundRect(-h, -h, size, size, size / 4, size / 4);

            if (v == 0) {
                g2.setFont(new Font(FONT, Font.BOLD, h));
                g2.drawString("?", -g2.getFontMetrics().stringWidth("?") / 2, h / 3);
                return;
            }
            // 6 點紅色、1 點綠色、其他黑色（沿用原程式）
            g2.setColor(v == 6 ? Color.RED : v == 1 ? Color.GREEN : Color.BLACK);
            int o = size / 4, r = Math.max(2, size / 11);
            if (v % 2 == 1) pip(g2, 0, 0, r);
            if (v >= 2) { pip(g2, -o, -o, r); pip(g2, o, o, r); }
            if (v >= 4) { pip(g2, o, -o, r); pip(g2, -o, o, r); }
            if (v == 6) { pip(g2, -o, 0, r); pip(g2, o, 0, r); }
        }

        static void pip(Graphics2D g, int x, int y, int r) {
            g.fillOval(x - r, y - r, r * 2, r * 2);
        }
    }
}
