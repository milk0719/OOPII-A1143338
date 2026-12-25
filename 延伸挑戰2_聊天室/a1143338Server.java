import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class a1143338Server {

    static final int PORT = 5000;
    static final int MAX_PLAYERS = 6;

    // 排行榜：玩家名稱 -> 勝場（玩家離線後仍保留，伺服器關閉才清除）
    static final HashMap<String, Integer> wins = new HashMap<>();
    static final LinkedHashMap<String, Player> players = new LinkedHashMap<>(); // 線上玩家
    static final LinkedHashMap<String, int[]> round = new LinkedHashMap<>();    // 本局兩顆骰子點數
    static final Random rand = new Random();

    static class Player {
        PrintWriter out;
        int count = 0;
        int total = 0;
        Player(PrintWriter out) { this.out = out; }
    }

    public static void main(String[] args) throws IOException {
        try (ServerSocket server = new ServerSocket(PORT)) {
            System.out.println("骰子伺服器啟動，連接埠 " + PORT);
            while (true) {
                Socket socket = server.accept();
                new Thread(() -> handle(socket)).start();
            }
        }
    }

    static void handle(Socket socket) {
        String name = null;
        try (Socket s = socket;
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(
                     new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true)) {
            String line;
            while ((line = in.readLine()) != null) {
                if (name == null) {
                    if (line.startsWith("JOIN\t")) name = join(line.substring(5).trim(), out);
                } else if (line.equals("ROLL")) {
                    roll(name);
                } else if (line.equals("RANK")) {
                    rank(out);
                } else if (line.startsWith("SAY ")) {
                    say(name, line.substring(4));
                }
            }
        } catch (IOException e) {
            System.out.println("連線中斷：" + e.getMessage());
        } finally {
            if (name != null) leave(name);
        }
    }

    static synchronized String join(String name, PrintWriter out) {
        String error = null;
        if (name.isEmpty() || name.length() > 10 || name.matches(".*[,:\\t].*"))
            error = "名稱需為 1 到 10 個字，且不可包含逗號或冒號";
        else if (players.containsKey(name)) error = "這個名稱已經有人使用";
        else if (players.size() >= MAX_PLAYERS) error = "房間已滿";
        if (error != null) {
            out.println("ERR\t" + error);
            return null;
        }
        players.put(name, new Player(out));
        wins.putIfAbsent(name, 0);
        out.println("OK");
        broadcast("PLAYERS\t" + String.join("\t", players.keySet()));
        for (String rolled : round.keySet()) broadcast("ROLLED\t" + rolled); // 重建畫面後，所有人都要補收
        System.out.println(name + " 加入遊戲");
        return name;
    }

    static synchronized void leave(String name) {
        players.remove(name);
        round.remove(name);
        if (players.size() < 2) round.clear();
        broadcast("PLAYERS\t" + String.join("\t", players.keySet()));
        for (String rolled : round.keySet()) broadcast("ROLLED\t" + rolled);
        System.out.println(name + " 離開遊戲");
        finishIfReady();
    }

    static synchronized void roll(String name) {
        Player p = players.get(name);
        if (players.size() < 2) {
            p.out.println("ERR\t至少需要兩位玩家才能開始");
            return;
        }
        if (round.containsKey(name)) return; // 每局只能擲一次
        round.put(name, new int[]{rand.nextInt(6) + 1, rand.nextInt(6) + 1}); // 點數由伺服器決定
        broadcast("ROLLED\t" + name);
        finishIfReady();
    }

    // 所有人都擲完後判定勝負：兩顆總和最高者得勝，全部同分則平手
    static synchronized void finishIfReady() {
        if (players.size() < 2 || round.size() < players.size()) return;
        int max = 0;
        for (int[] d : round.values()) max = Math.max(max, d[0] + d[1]);
        List<String> winners = new ArrayList<>();
        StringBuilder result = new StringBuilder("RESULT\t");
        for (Map.Entry<String, int[]> e : round.entrySet()) {
            int[] d = e.getValue();
            if (d[0] + d[1] == max) winners.add(e.getKey());
            result.append(e.getKey()).append(':').append(d[0]).append(':').append(d[1]).append(',');
        }
        if (winners.size() == round.size()) winners.clear();
        for (String w : winners) wins.merge(w, 1, Integer::sum);
        result.append('\t').append(String.join(",", winners));
        broadcast(result.toString());

        for (Map.Entry<String, Player> e : players.entrySet()) {
            Player p = e.getValue();
            p.count++;
            int[] d = round.get(e.getKey());
            p.total += d[0] + d[1];
            p.out.println("STATS\t" + p.count + "\t" + p.total + "\t"
                    + String.format("%.2f", (double) p.total / p.count));
        }
        round.clear();
    }

    // RANK 指令：依勝場由高到低回傳前三名
    static synchronized void rank(PrintWriter out) {
        List<Map.Entry<String, Integer>> list = new ArrayList<>(wins.entrySet());
        list.sort(Map.Entry.<String, Integer>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey()));
        StringBuilder sb = new StringBuilder("RANK");
        for (int i = 0; i < Math.min(3, list.size()); i++)
            sb.append('\t').append(list.get(i).getKey()).append(':').append(list.get(i).getValue());
        out.println(sb);
    }

    // SAY 指令：把聊天訊息廣播給每位玩家（發話者名稱由伺服器加上，無法冒名）
    static synchronized void say(String name, String text) {
        text = text.replace('\t', ' ').trim(); // Tab 是協定的分隔字元，先換成空白
        if (text.isEmpty()) return;
        if (text.length() > 100) text = text.substring(0, 100);
        broadcast("SAY\t" + name + "\t" + text);
    }

    static synchronized void broadcast(String msg) {
        for (Player p : players.values()) p.out.println(msg);
    }
}
