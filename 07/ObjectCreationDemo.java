import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.TitledBorder;

/**
 * Step-by-step walkthrough of object creation:
 *
 * <pre>
 *   Point p = new Point(3, 4);   // new, dup, iconst_3, iconst_4, invokespecial
 *   int result = p.distanceSquared(); // aload_1, invokevirtual, istore_2
 * </pre>
 *
 * The demo follows the two references that {@code new} + {@code dup} leave on
 * the operand stack: one is consumed by {@code invokespecial <init>} as
 * {@code this}, the other is stored into the local variable {@code p}.
 *
 * Run with:
 * javac ObjectCreationDemo.java
 * java ObjectCreationDemo
 */
public class ObjectCreationDemo {

    private static final Color CODE_COLOR = new Color(21, 101, 192);
    private static final Color DEMO_COLOR = new Color(93, 93, 93);
    private static final Color VALUE_FILL = new Color(232, 240, 254);
    private static final Color FRESH_FILL = new Color(66, 133, 244);
    private static final Color READ_COLOR = new Color(244, 180, 0);
    private static final Color EMPTY_FILL = new Color(250, 250, 250);
    private static final Color GRID_LINE = new Color(174, 180, 186);
    private static final Color HIGHLIGHT_BG = new Color(232, 240, 254);
    private static final Color MUTED = new Color(117, 117, 117);
    private static final Color RETURN_COLOR = new Color(46, 125, 50);

    private static final Font CODE_FONT = new Font(Font.MONOSPACED, Font.BOLD, 13);
    private static final Font MONO = new Font(Font.MONOSPACED, Font.PLAIN, 12);
    private static final Font MONO_SMALL = new Font(Font.MONOSPACED, Font.PLAIN, 10);
    private static final Font SANS_SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 11);

    // ---- bytecode of the three methods (javac 21) ----
    private record Insn(int offset, String opcode, String operand, String effect) {
    }

    private static final List<Insn> MAIN = List.of(
            new Insn(0, "new", "Point", "allocate, push ref"),
            new Insn(3, "dup", "", "duplicate the ref"),
            new Insn(4, "iconst_3", "", "push 3 (x)"),
            new Insn(5, "iconst_4", "", "push 4 (y)"),
            new Insn(6, "invokespecial", "<init>", "consume this + args"),
            new Insn(9, "astore_1", "", "store the other ref into p"),
            new Insn(10, "aload_1", "", "push p"),
            new Insn(11, "invokevirtual", "#12 distanceSquared", "call p.distanceSquared()"),
            new Insn(14, "istore_2", "", "store into result (slot 2)"),
            new Insn(15, "return", "", "main returns"));

    private static final List<Insn> INIT = List.of(
            new Insn(0, "aload_0", "", "push this"),
            new Insn(1, "invokespecial", "super()", "Object.<init> consumes this"),
            new Insn(4, "aload_0", "", "push this"),
            new Insn(5, "iload_1", "", "push x = 3"),
            new Insn(6, "putfield", "Point.x", "write this.x"),
            new Insn(9, "aload_0", "", "push this"),
            new Insn(10, "iload_2", "", "push y = 4"),
            new Insn(11, "putfield", "Point.y", "write this.y"),
            new Insn(14, "return", "", "constructor returns"));

    private static final List<Insn> DISTANCE = List.of(
            new Insn(0, "aload_0", "", "push this"),
            new Insn(1, "getfield", "Point.x", "push x"),
            new Insn(4, "aload_0", "", "push this"),
            new Insn(5, "getfield", "Point.x", "push x"),
            new Insn(8, "imul", "", "x * x"),
            new Insn(9, "aload_0", "", "push this"),
            new Insn(10, "getfield", "Point.y", "push y"),
            new Insn(13, "aload_0", "", "push this"),
            new Insn(14, "getfield", "Point.y", "push y"),
            new Insn(17, "imul", "", "y * y"),
            new Insn(18, "iadd", "", "x*x + y*y"),
            new Insn(19, "ireturn", "", "return the squared distance"));

    // ---- snapshots ----
    private record Slot(String name, String value, String type) {
        boolean empty() {
            return name.isEmpty();
        }
    }

    private record Val(String text, boolean ref, boolean fresh) {
    }

    private record Frame(String name, List<Slot> locals, List<Val> stack, int pc, boolean waiting) {
    }

    private record Snapshot(List<Frame> frames, boolean hasObject, int x, int y,
                            boolean xFresh, boolean yFresh, String description) {
    }

    private static Val ref(boolean fresh) {
        return new Val("ref", true, fresh);
    }

    private static Val num(int v, boolean fresh) {
        return new Val(String.valueOf(v), false, fresh);
    }

    private static Frame mainFrame(int pc, List<Val> stack, String p, String s, boolean waiting) {
        return new Frame("main()", List.of(
                new Slot("args", "args", "ref"),
                new Slot("p", p, "ref"),
                new Slot("result", s, "int")), stack, pc, waiting);
    }

    private static Frame initFrame(int pc, List<Val> stack, boolean waiting) {
        return new Frame("Point.<init>(int, int)", List.of(
                new Slot("this", "ref", "ref"),
                new Slot("x", "3", "int"),
                new Slot("y", "4", "int")), stack, pc, waiting);
    }

    private static Frame distanceFrame(int pc, List<Val> stack, boolean waiting) {
        return new Frame("Point.distanceSquared()", List.of(
                new Slot("this", "ref", "ref")), stack, pc, waiting);
    }

    private final List<Snapshot> snapshots = new ArrayList<>();
    private int step;

    private JButton stepButton;
    private JButton runButton;
    private JButton resetButton;
    private JLabel progressLabel;
    private JTextArea descriptionArea;
    private SourceView sourceView;
    private BytecodeView bytecodeView;
    private HeapView heapView;
    private FrameStackView frameView;
    private Timer timer;

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "--render".equals(args[0])) {
            renderPreviews(args[1]);
            return;
        }
        SwingUtilities.invokeLater(ObjectCreationDemo::new);
    }

    private static void renderPreviews(String dir) throws Exception {
        System.setProperty("java.awt.headless", "true");
        File out = new File(dir);
        out.mkdirs();
        List<Snapshot> snaps = buildSnapshots();
        int[] steps = {2, 10, 25, 28, 31};
        String[] names = {"01-after-dup", "02-putfield-x", "03-stack-peak",
                "04-distance-squared", "05-done"};
        for (int k = 0; k < steps.length; k++) {
            Snapshot s = snaps.get(Math.min(steps[k], snaps.size() - 1));
            HeapView hv = new HeapView();
            hv.setSize(700, 120);
            hv.setOpaque(false);
            hv.set(s);
            FrameStackView fv = new FrameStackView();
            fv.setSize(700, 500);
            fv.setOpaque(false);
            fv.set(s);
            int scale = 2;
            int fh = fv.contentBottom() - fv.contentTop();
            int ih = 120 + 10 + fh;
            BufferedImage img = new BufferedImage(700 * scale, ih * scale, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.scale(scale, scale);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 700, ih);
            hv.paint(g);
            g.translate(0, 130 - fv.contentTop());
            fv.paint(g);
            g.dispose();
            ImageIO.write(img, "png", new File(out, names[k] + ".png"));
        }
        System.out.println("rendered to " + out.getAbsolutePath());
    }

    private ObjectCreationDemo() {
        createAndShowGui();
    }

    private void createAndShowGui() {
        JFrame frame = new JFrame("JVM object creation demo — new + dup + invokespecial <init>");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLayout(new BorderLayout());

        JPanel control = new JPanel();
        control.setLayout(new BoxLayout(control, BoxLayout.Y_AXIS));
        control.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        stepButton = new JButton("Step ▶");
        stepButton.setFont(CODE_FONT);
        runButton = new JButton("Run");
        resetButton = new JButton("Reset");
        progressLabel = new JLabel();
        progressLabel.setFont(MONO);
        progressLabel.setForeground(MUTED);
        control.add(row("execution", stepButton, runButton, resetButton, progressLabel));

        sourceView = new SourceView();
        bytecodeView = new BytecodeView();

        JPanel leftColumn = new JPanel();
        leftColumn.setLayout(new BoxLayout(leftColumn, BoxLayout.Y_AXIS));
        leftColumn.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        leftColumn.add(sourceView);
        leftColumn.add(bytecodeView);

        heapView = new HeapView();
        frameView = new FrameStackView();

        JPanel rightColumn = new JPanel();
        rightColumn.setLayout(new BoxLayout(rightColumn, BoxLayout.Y_AXIS));
        rightColumn.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        rightColumn.add(heapView);
        rightColumn.add(frameView);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftColumn, rightColumn);
        split.setBorder(null);
        split.setContinuousLayout(true);
        split.setResizeWeight(0.42);

        descriptionArea = new JTextArea(4, 0);
        descriptionArea.setEditable(false);
        descriptionArea.setLineWrap(true);
        descriptionArea.setWrapStyleWord(true);
        descriptionArea.setFont(MONO);
        descriptionArea.setBackground(Color.WHITE);
        descriptionArea.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(224, 224, 224)),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));

        frame.add(control, BorderLayout.NORTH);
        frame.add(split, BorderLayout.CENTER);
        frame.add(descriptionArea, BorderLayout.SOUTH);

        timer = new Timer(900, e -> doStep());
        stepButton.addActionListener(e -> doStep());
        runButton.addActionListener(e -> startRun());
        resetButton.addActionListener(e -> resetDemo());

        resetDemo();
        frame.setSize(1420, 940);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        split.setDividerLocation(0.42);
    }

    private void doStep() {
        if (step >= snapshots.size() - 1) {
            timer.stop();
            return;
        }
        step++;
        refreshView();
        if (step == snapshots.size() - 1) {
            timer.stop();
            stepButton.setEnabled(false);
            runButton.setEnabled(false);
        }
    }

    private void startRun() {
        if (step >= snapshots.size() - 1) {
            return;
        }
        stepButton.setEnabled(false);
        runButton.setEnabled(false);
        timer.start();
    }

    private void resetDemo() {
        timer.stop();
        snapshots.clear();
        snapshots.addAll(buildSnapshots());
        step = 0;
        stepButton.setEnabled(true);
        runButton.setEnabled(true);
        refreshView();
    }

    private void refreshView() {
        Snapshot s = snapshots.get(step);
        Frame top = s.frames().isEmpty() ? null : s.frames().get(s.frames().size() - 1);
        sourceView.set(s);
        bytecodeView.set(s);
        heapView.set(s);
        frameView.set(s);
        progressLabel.setText("   step " + step + " / " + (snapshots.size() - 1));
        descriptionArea.setText(s.description());
        descriptionArea.setCaretPosition(0);
    }

    // ---- snapshot script ----

    private static List<Snapshot> buildSnapshots() {
        List<Snapshot> list = new ArrayList<>();
        List<Frame> frames = new ArrayList<>();

        // 0: frame pushed
        list.add(new Snapshot(List.of(mainFrame(0, List.of(), "—", "—", false)),
                false, 0, 0, false, false,
                "main 的帧入栈：局部变量表有 args、p、result；p 和 result 还没有值（显示为 —），操作数栈为空。"));

        // 1: new
        list.add(new Snapshot(List.of(mainFrame(3, List.of(ref(true)), "—", "—", false)),
                true, 0, 0, false, false,
                "new Point：在堆上分配一个 Point 对象（x、y 默认为 0），把它的引用压到操作数栈。"));

        // 2: dup
        list.add(new Snapshot(List.of(mainFrame(4, List.of(ref(false), ref(true)), "—", "—", false)),
                true, 0, 0, false, false,
                "dup：复制栈顶的引用。现在栈上有两个 ref，指向同一个对象。"));

        // 3: iconst_3
        list.add(new Snapshot(List.of(mainFrame(5, List.of(ref(false), ref(false), num(3, true)), "—", "—", false)),
                true, 0, 0, false, false,
                "iconst_3：压入第一个实参 3。"));

        // 4: iconst_4
        list.add(new Snapshot(List.of(mainFrame(6,
                        List.of(ref(false), ref(false), num(3, false), num(4, true)), "—", "—", false)),
                true, 0, 0, false, false,
                "iconst_4：压入第二个实参 4。栈上现在是 ref、ref、3、4 四个单位。"));

        // 5: invokespecial <init>
        List<Frame> f5 = new ArrayList<>();
        f5.add(mainFrame(6, List.of(ref(false)), "—", "—", true));
        f5.add(initFrame(0, List.of(), false));
        list.add(new Snapshot(f5, true, 0, 0, false, false,
                "invokespecial <init>：弹出 this、3、4，压入 <init> 帧；main 的栈上还剩一个 ref，暂停在 pc = 9。"));
        frames = f5;

        // 6: <init> aload_0
        List<Frame> f6 = new ArrayList<>();
        f6.add(mainFrame(6, List.of(ref(false)), "—", "—", true));
        f6.add(initFrame(1, List.of(ref(true)), false));
        list.add(new Snapshot(f6, true, 0, 0, false, false,
                "<init> aload_0：把 this 压栈，准备调用父类构造器。"));

        // 7: invokespecial Object.<init>
        List<Frame> f7 = new ArrayList<>();
        f7.add(mainFrame(6, List.of(ref(false)), "—", "—", true));
        f7.add(initFrame(4, List.of(), false));
        list.add(new Snapshot(f7, true, 0, 0, false, false,
                "invokespecial Object.<init>：消费 this，调用父类构造器；这一步不展开。"));

        // 8: aload_0
        List<Frame> f8 = new ArrayList<>();
        f8.add(mainFrame(6, List.of(ref(false)), "—", "—", true));
        f8.add(initFrame(5, List.of(ref(true)), false));
        list.add(new Snapshot(f8, true, 0, 0, false, false,
                "<init> aload_0：再次把 this 压栈，准备写 x 字段。"));

        // 9: iload_1
        List<Frame> f9 = new ArrayList<>();
        f9.add(mainFrame(6, List.of(ref(false)), "—", "—", true));
        f9.add(initFrame(6, List.of(ref(false), num(3, true)), false));
        list.add(new Snapshot(f9, true, 0, 0, false, false,
                "<init> iload_1：把参数 x = 3 压栈。"));

        // 10: putfield x
        List<Frame> f10 = new ArrayList<>();
        f10.add(mainFrame(6, List.of(ref(false)), "—", "—", true));
        f10.add(initFrame(9, List.of(), false));
        list.add(new Snapshot(f10, true, 3, 0, true, false,
                "putfield Point.x：弹出 this 和 3，把 3 写进对象的 x 字段。"));

        // 11: aload_0
        List<Frame> f11 = new ArrayList<>();
        f11.add(mainFrame(6, List.of(ref(false)), "—", "—", true));
        f11.add(initFrame(10, List.of(ref(true)), false));
        list.add(new Snapshot(f11, true, 3, 0, false, false,
                "<init> aload_0：把 this 压栈，准备写 y 字段。"));

        // 12: iload_2
        List<Frame> f12 = new ArrayList<>();
        f12.add(mainFrame(6, List.of(ref(false)), "—", "—", true));
        f12.add(initFrame(11, List.of(ref(false), num(4, true)), false));
        list.add(new Snapshot(f12, true, 3, 0, false, false,
                "<init> iload_2：把参数 y = 4 压栈。"));

        // 13: putfield y
        List<Frame> f13 = new ArrayList<>();
        f13.add(mainFrame(6, List.of(ref(false)), "—", "—", true));
        f13.add(initFrame(14, List.of(), false));
        list.add(new Snapshot(f13, true, 3, 4, false, true,
                "putfield Point.y：把 4 写进对象的 y 字段，构造函数体结束。"));

        // 14: return
        List<Frame> f14 = new ArrayList<>();
        f14.add(mainFrame(9, List.of(ref(false)), "—", "—", false));
        list.add(new Snapshot(f14, true, 3, 4, false, false,
                "<init> return：<init> 帧弹出；main 从 pc = 9 继续，栈上还留着 new + dup 的第二个 ref。"));

        // 15: astore_1
        list.add(new Snapshot(List.of(mainFrame(10, List.of(), "ref", "—", false)),
                true, 3, 4, false, false,
                "astore_1：把剩下的 ref 存进局部变量 p（slot 1）。"));

        // 16: aload_1
        list.add(new Snapshot(List.of(mainFrame(11, List.of(ref(true)), "ref", "—", false)),
                true, 3, 4, false, false,
                "aload_1：把 p 压栈，准备调用 distanceSquared()。"));

        // 17: invokevirtual distanceSquared
        List<Frame> f17 = new ArrayList<>();
        f17.add(mainFrame(11, List.of(), "ref", "—", true));
        f17.add(distanceFrame(0, List.of(), false));
        list.add(new Snapshot(f17, true, 3, 4, false, false,
                "invokevirtual distanceSquared：弹出 p 作为 this，压入 distanceSquared 帧；main 暂停在 pc = 14。"));

        // 18: aload_0
        List<Frame> f18 = new ArrayList<>();
        f18.add(mainFrame(11, List.of(), "ref", "—", true));
        f18.add(distanceFrame(1, List.of(ref(true)), false));
        list.add(new Snapshot(f18, true, 3, 4, false, false,
                "distanceSquared aload_0：把 this 压栈，准备读第一个 x。"));

        // 19: getfield x
        List<Frame> f19 = new ArrayList<>();
        f19.add(mainFrame(11, List.of(), "ref", "—", true));
        f19.add(distanceFrame(4, List.of(num(3, true)), false));
        list.add(new Snapshot(f19, true, 3, 4, false, false,
                "getfield Point.x：弹出 this，把第一个 x = 3 压栈。"));

        // 20: aload_0
        List<Frame> f20 = new ArrayList<>();
        f20.add(mainFrame(11, List.of(), "ref", "—", true));
        f20.add(distanceFrame(5, List.of(num(3, false), ref(true)), false));
        list.add(new Snapshot(f20, true, 3, 4, false, false,
                "aload_0：把 this 再压一次，准备读第二个 x。"));

        // 21: getfield x
        List<Frame> f21 = new ArrayList<>();
        f21.add(mainFrame(11, List.of(), "ref", "—", true));
        f21.add(distanceFrame(8, List.of(num(3, false), num(3, true)), false));
        list.add(new Snapshot(f21, true, 3, 4, false, false,
                "getfield Point.x：把第二个 x = 3 压栈。"));

        // 22: imul
        List<Frame> f22 = new ArrayList<>();
        f22.add(mainFrame(11, List.of(), "ref", "—", true));
        f22.add(distanceFrame(9, List.of(num(9, true)), false));
        list.add(new Snapshot(f22, true, 3, 4, false, false,
                "imul：弹出两个 3，把 x² = 9 压回栈。"));

        // 23: aload_0
        List<Frame> f23 = new ArrayList<>();
        f23.add(mainFrame(11, List.of(), "ref", "—", true));
        f23.add(distanceFrame(10, List.of(num(9, false), ref(true)), false));
        list.add(new Snapshot(f23, true, 3, 4, false, false,
                "aload_0：把 this 压栈，此时栈上同时有 x² 和引用，深度达到 3 的前一步。"));

        // 24: getfield y
        List<Frame> f24 = new ArrayList<>();
        f24.add(mainFrame(11, List.of(), "ref", "—", true));
        f24.add(distanceFrame(13, List.of(num(9, false), num(4, true)), false));
        list.add(new Snapshot(f24, true, 3, 4, false, false,
                "getfield Point.y：把第一个 y = 4 压栈。"));

        // 25: aload_0
        List<Frame> f25 = new ArrayList<>();
        f25.add(mainFrame(11, List.of(), "ref", "—", true));
        f25.add(distanceFrame(14, List.of(num(9, false), num(4, false), ref(true)), false));
        list.add(new Snapshot(f25, true, 3, 4, false, false,
                "aload_0：再把 this 压栈，操作数栈达到峰值 3（9、4、ref）。"));

        // 26: getfield y
        List<Frame> f26 = new ArrayList<>();
        f26.add(mainFrame(11, List.of(), "ref", "—", true));
        f26.add(distanceFrame(17, List.of(num(9, false), num(4, false), num(4, true)), false));
        list.add(new Snapshot(f26, true, 3, 4, false, false,
                "getfield Point.y：把第二个 y = 4 压栈。"));

        // 27: imul
        List<Frame> f27 = new ArrayList<>();
        f27.add(mainFrame(11, List.of(), "ref", "—", true));
        f27.add(distanceFrame(18, List.of(num(9, false), num(16, true)), false));
        list.add(new Snapshot(f27, true, 3, 4, false, false,
                "imul：弹出两个 4，把 y² = 16 压回栈。"));

        // 28: iadd
        List<Frame> f28 = new ArrayList<>();
        f28.add(mainFrame(11, List.of(), "ref", "—", true));
        f28.add(distanceFrame(19, List.of(num(25, true)), false));
        list.add(new Snapshot(f28, true, 3, 4, false, false,
                "iadd：弹出 9 和 16，把 25 压回栈。"));

        // 29: ireturn
        List<Frame> f29 = new ArrayList<>();
        f29.add(mainFrame(14, List.of(num(25, true)), "ref", "—", false));
        list.add(new Snapshot(f29, true, 3, 4, false, false,
                "ireturn：distanceSquared 帧弹出，25 压回 main 的栈。"));

        // 30: istore_2
        list.add(new Snapshot(List.of(mainFrame(15, List.of(), "ref", "25", false)),
                true, 3, 4, false, false,
                "istore_2：把 25 存进 result（slot 2）。"));

        // 31: return
        list.add(new Snapshot(List.of(), true, 3, 4, false, false,
                "main return：帧栈清空；对象留在堆上，p.x = 3、p.y = 4，result = 25。"));

        return list;
    }

    // ---- layout helpers ----

    private static JLabel rowCaption(String text, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(new Font(Font.SANS_SERIF, Font.ITALIC, 11));
        label.setForeground(color);
        label.setPreferredSize(new Dimension(96, 18));
        return label;
    }

    private static JPanel row(String caption, Component... items) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(rowCaption(caption, DEMO_COLOR));
        for (Component c : items) {
            p.add(c);
        }
        return p;
    }

    // ---- source panel ----

    private static final class SourceView extends JPanel {
        private static final String[] LINES = {
                "class Point {",
                "    int x;",
                "    int y;",
                "    Point(int x, int y) {",
                "        this.x = x;",
                "        this.y = y;",
                "    }",
                "    int distanceSquared() {",
                "        return x * x + y * y;",
                "    }",
                "}",
                "",
                "public class Demo {",
                "    public static void main(String[] args) {",
                "        Point p = new Point(3, 4);",
                "        int result = p.distanceSquared();",
                "    }",
                "}"
        };

        private int active = -1;

        SourceView() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(500, 440));
            setMinimumSize(new Dimension(440, 400));
            setBorder(new TitledBorder("Point.java / Demo.java"));
        }

        void set(Snapshot s) {
            active = -1;
            if (!s.frames().isEmpty()) {
                Frame f = s.frames().get(s.frames().size() - 1);
                if (f.name().startsWith("Point.<init>")) {
                    active = f.pc() <= 1 ? 4 : (f.pc() <= 9 ? 5 : 6);
                } else if (f.name().startsWith("Point.distanceSquared")) {
                    active = 8;
                } else {
                    active = f.pc() <= 9 ? 15 : 16;
                }
            }
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int lineHeight = 21;
            int top = 16;
            for (int i = 0; i < LINES.length; i++) {
                int lineNo = i + 1;
                int y = top + i * lineHeight;
                if (lineNo == active) {
                    g.setColor(HIGHLIGHT_BG);
                    g.fillRect(8, y - 3, getWidth() - 16, lineHeight);
                    g.setColor(CODE_COLOR);
                    g.fillRect(8, y - 3, 3, lineHeight);
                }
                g.setFont(MONO_SMALL);
                g.setColor(MUTED);
                String num = String.valueOf(lineNo);
                g.drawString(num, 30 - g.getFontMetrics().stringWidth(num), y + 12);
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
                g.setColor(new Color(33, 33, 33));
                g.drawString(LINES[i], 46, y + 12);
            }
        }
    }

    // ---- bytecode panel ----

    private static final class BytecodeView extends JPanel {
        private static final int ROW_H = 30;
        private Snapshot snap;
        private List<Insn> insns = MAIN;

        BytecodeView() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(500, 380));
            setMinimumSize(new Dimension(440, 340));
            setBorder(new TitledBorder("bytecode — main()"));
        }

        void set(Snapshot s) {
            snap = s;
            if (!s.frames().isEmpty()) {
                String name = s.frames().get(s.frames().size() - 1).name();
                if (name.startsWith("Point.<init>")) {
                    insns = INIT;
                    setBorder(new TitledBorder("bytecode — Point.<init>(int, int)"));
                } else if (name.startsWith("Point.distanceSquared")) {
                    insns = DISTANCE;
                    setBorder(new TitledBorder("bytecode — Point.distanceSquared()"));
                } else {
                    insns = MAIN;
                    setBorder(new TitledBorder("bytecode — main()"));
                }
            }
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (snap == null) {
                return;
            }
            int active = -1;
            if (!snap.frames().isEmpty()) {
                Frame f = snap.frames().get(snap.frames().size() - 1);
                active = Math.min(f.pc(), insns.size() - 1);
                for (int i = 0; i < insns.size(); i++) {
                    if (insns.get(i).offset() == f.pc()) {
                        active = i;
                        break;
                    }
                }
            }

            int top = 10;
            g.setColor(new Color(238, 238, 238));
            g.drawLine(158, top, 158, top + insns.size() * ROW_H);
            for (int i = 0; i < insns.size(); i++) {
                Insn ins = insns.get(i);
                int y = top + i * ROW_H;
                if (i == active) {
                    g.setColor(HIGHLIGHT_BG);
                    g.fillRect(8, y, getWidth() - 16, ROW_H - 2);
                    g.setColor(CODE_COLOR);
                    g.fillRect(8, y, 3, ROW_H - 2);
                }
                g.setFont(MONO_SMALL);
                g.setColor(MUTED);
                g.drawString(String.valueOf(ins.offset()), 26, y + 20);
                g.setFont(CODE_FONT);
                g.setColor(i == active ? CODE_COLOR : new Color(33, 33, 33));
                g.drawString(ins.opcode(), 46, y + 20);
                if (!ins.operand().isEmpty()) {
                    g.setFont(MONO);
                    g.setColor(DEMO_COLOR);
                    g.drawString(ins.operand(), 164, y + 20);
                }
                g.setFont(SANS_SMALL);
                g.setColor(MUTED);
                g.drawString("// " + ins.effect(), 274, y + 20);
            }
        }
    }

    // ---- heap panel ----

    private static final class HeapView extends JPanel {
        private Snapshot snap;

        HeapView() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(700, 120));
            setMinimumSize(new Dimension(640, 110));
            setBorder(new TitledBorder("heap — objects"));
        }

        void set(Snapshot s) {
            snap = s;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (snap == null) {
                return;
            }
            g.setFont(MONO);
            g.setColor(MUTED);
            g.drawString(snap.hasObject() ? "Point@1" : "no object yet", 20, 34);

            if (snap.hasObject()) {
                g.setFont(SANS_SMALL);
                g.setColor(MUTED);
                g.drawString("x", 40, 52);
                g.drawString("y", 160, 52);
                paintField(g, 40, 56, snap.x(), snap.xFresh());
                paintField(g, 160, 56, snap.y(), snap.yFresh());
            }
        }

        private void paintField(Graphics2D g, int x, int y, int value, boolean fresh) {
            g.setColor(fresh ? FRESH_FILL : VALUE_FILL);
            g.fillRect(x, y, 90, 36);
            g.setColor(GRID_LINE);
            g.drawRect(x, y, 90, 36);
            g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 16));
            g.setColor(fresh ? Color.WHITE : new Color(33, 33, 33));
            String v = String.valueOf(value);
            g.drawString(v, x + (90 - g.getFontMetrics().stringWidth(v)) / 2, y + 25);
        }
    }

    // ---- frame stack panel ----

    private static final class FrameStackView extends JPanel {
        private static final int CARD_W = 660;
        private static final int CARD_H = 150;
        private static final int CARD_GAP = 12;

        private Snapshot snap;

        FrameStackView() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(700, 500));
            setMinimumSize(new Dimension(640, 460));
        }

        void set(Snapshot s) {
            snap = s;
            repaint();
        }

        private int bottom() {
            return getHeight() - 40;
        }

        private int titleY() {
            if (snap.frames().isEmpty()) {
                return 24;
            }
            int top = bottom() - snap.frames().size() * CARD_H
                    - (snap.frames().size() - 1) * CARD_GAP;
            return Math.max(24, top - 30);
        }

        int contentTop() {
            return snap.frames().isEmpty() ? 0 : titleY() - 16;
        }

        int contentBottom() {
            return snap.frames().isEmpty() ? 120 : bottom() + 8;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (snap == null) {
                return;
            }
            g.setFont(MONO);
            g.setColor(MUTED);
            g.drawString(snap.frames().isEmpty() ? "call stack — empty"
                    : "call stack — top frame is running", 30, titleY());

            int bottom = bottom();
            int count = snap.frames().size();
            for (int i = 0; i < count; i++) {
                Frame f = snap.frames().get(i);
                int y = bottom - (i + 1) * CARD_H - i * CARD_GAP;
                paintFrame(g, 30, y, f, i == count - 1);
            }
        }

        private void paintFrame(Graphics2D g, int x, int y, Frame f, boolean top) {
            g.setColor(top ? HIGHLIGHT_BG : new Color(250, 250, 250));
            g.fillRoundRect(x, y, CARD_W, CARD_H, 14, 14);
            g.setColor(top ? CODE_COLOR : GRID_LINE);
            g.setStroke(new BasicStroke(top ? 2.2f : 1f));
            g.drawRoundRect(x, y, CARD_W, CARD_H, 14, 14);
            g.setStroke(new BasicStroke(1f));

            g.setFont(CODE_FONT);
            g.setColor(new Color(33, 33, 33));
            g.drawString(f.name(), x + 16, y + 26);

            g.setFont(SANS_SMALL);
            g.setColor(f.waiting() ? MUTED : CODE_COLOR);
            String state = f.waiting() ? "waiting" : "running";
            g.drawString(state, x + CARD_W - 16 - g.getFontMetrics().stringWidth(state), y + 26);

            g.setFont(SANS_SMALL);
            g.setColor(MUTED);
            g.drawString("local variable table", x + 16, y + 48);
            g.drawString("operand stack", x + 400, y + 48);

            int lx = x + 16;
            int ly = y + 54;
            int cellW = 120;
            int cellH = 50;
            int localCount = f.locals().size();
            for (int i = 0; i < localCount; i++) {
                Slot slot = f.locals().get(i);
                int cx = lx + i * cellW;
                g.setColor(slot.empty() ? EMPTY_FILL : VALUE_FILL);
                g.fillRect(cx, ly, cellW, cellH);
                if (!slot.empty()) {
                    g.setFont(MONO_SMALL);
                    g.setColor(new Color(33, 33, 33));
                    g.drawString(slot.name(), cx + 8, ly + 15);
                    if (!slot.type().isEmpty()) {
                        g.setColor(MUTED);
                        g.drawString(slot.type(), cx + cellW - 8 - g.getFontMetrics().stringWidth(slot.type()), ly + 15);
                    }
                    g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 14));
                    g.setColor(new Color(33, 33, 33));
                    String v = slot.value();
                    g.drawString(v, cx + cellW / 2 - g.getFontMetrics().stringWidth(v) / 2, ly + 33);
                }
                g.setFont(SANS_SMALL);
                g.setColor(MUTED);
                String idx = "slot " + i;
                g.drawString(idx, cx + cellW / 2 - g.getFontMetrics().stringWidth(idx) / 2, ly + 47);
            }
            g.setColor(GRID_LINE);
            for (int i = 1; i < localCount; i++) {
                g.drawLine(lx + i * cellW, ly, lx + i * cellW, ly + cellH);
            }
            g.drawRect(lx, ly, localCount * cellW, cellH);

            int sx = x + 400;
            int sy = y + 54;
            int rowH = 17;
            int stackRows = 4;
            for (int u = 0; u < stackRows; u++) {
                int cy = sy + (stackRows - 1 - u) * rowH;
                Val val = u < f.stack().size() ? f.stack().get(u) : null;
                g.setColor(val == null ? EMPTY_FILL : (val.fresh() ? FRESH_FILL : VALUE_FILL));
                g.fillRect(sx, cy, 60, rowH);
                if (val != null) {
                    g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 11));
                    g.setColor(val.fresh() ? Color.WHITE : new Color(33, 33, 33));
                    g.drawString(val.text(), sx + 30 - g.getFontMetrics().stringWidth(val.text()) / 2, cy + 13);
                }
            }
            g.setColor(GRID_LINE);
            for (int u = 1; u < stackRows; u++) {
                g.drawLine(sx, sy + u * rowH, sx + 60, sy + u * rowH);
            }
            g.drawRect(sx, sy, 60, stackRows * rowH);

            g.setFont(MONO_SMALL);
            g.setColor(MUTED);
            int maxStack = f.name().startsWith("main") ? 4
                    : f.name().startsWith("Point.<init>") ? 2 : 3;
            g.drawString("depth " + f.stack().size() + " / " + maxStack + "  ·  pc " + f.pc(), x + 480, y + 86);
        }
    }
}
