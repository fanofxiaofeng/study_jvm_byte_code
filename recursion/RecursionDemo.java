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
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.TitledBorder;

/**
 * Step-by-step walkthrough of recursive calls: static int factorial(int n).
 *
 * <pre>
 *   factorial(3) calls factorial(2), which calls factorial(1); each call pushes a new frame.
 *   While a frame waits for its callee, its operand stack already holds n.
 * </pre>
 *
 * max_stack = 3, max_locals = 1, args_size = 1 for every factorial frame.
 * Step into pushes a callee frame; step over evaluates the call in one step.
 *
 * Run with:
 * javac RecursionDemo.java
 * java RecursionDemo
 */
public class RecursionDemo {

    // ---- shared design language with the other demos in this workspace ----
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

    // ---- bytecode of factorial(int) (javac 21, stack=3, locals=1, args_size=1) ----
    private record Insn(int offset, String mnemonic, String effect) {
    }

    private static final List<Insn> BYTECODE = List.of(
            new Insn(0, "iload_0", "push n"),
            new Insn(1, "iconst_1", "push 1"),
            new Insn(2, "if_icmpgt 9", "n > 1 ? goto 9"),
            new Insn(5, "iconst_1", "push 1 (the n == 1 answer)"),
            new Insn(6, "goto 17", "skip the recursive branch"),
            new Insn(9, "iload_0", "push n (kept for imul)"),
            new Insn(10, "iload_0", "push n (the argument)"),
            new Insn(11, "iconst_1", "push 1"),
            new Insn(12, "isub", "n - 1"),
            new Insn(13, "invokestatic", "call factorial(n - 1)"),
            new Insn(16, "imul", "n * result"),
            new Insn(17, "ireturn", "return"));

    /** One frame on the call stack. */
    private static final class Frame {
        final int n;
        final List<Integer> stack = new ArrayList<>();
        int pc;
        boolean waiting;

        Frame(int n) {
            this.n = n;
        }
    }

    /** The simulator: a call stack of factorial frames plus the current step. */
    private static final class Sim {
        final int start;
        final List<Frame> frames = new ArrayList<>();
        boolean done;
        int result;
        int steps;
        String description;

        Sim(int n) {
            start = n;
            frames.add(new Frame(n));
            description = "main calls factorial(" + n + "): first frame pushed, pc = 0.";
        }

        Frame top() {
            return frames.get(frames.size() - 1);
        }

        boolean stepInto() {
            return exec(false);
        }

        boolean stepOver() {
            return exec(true);
        }

        private int pop(Frame f) {
            return f.stack.remove(f.stack.size() - 1);
        }

        private boolean exec(boolean over) {
            if (done || steps > 500) {
                return false;
            }
            Frame f = top();
            int pc = f.pc;
            switch (pc) {
                case 0 -> {
                    f.stack.add(f.n);
                    f.pc = 1;
                    description = "factorial(" + f.n + ") iload_0: push n = " + f.n + ".";
                }
                case 1 -> {
                    f.stack.add(1);
                    f.pc = 2;
                    description = "factorial(" + f.n + ") iconst_1: push 1.";
                }
                case 2 -> {
                    int b = pop(f);
                    int a = pop(f);
                    if (a > b) {
                        f.pc = 5;
                        description = "factorial(" + f.n + ") if_icmpgt: " + f.n + " > 1, jump to 9 (recursive branch).";
                    } else {
                        f.pc = 3;
                        description = "factorial(" + f.n + ") if_icmpgt: " + f.n + " <= 1, fall through (base case).";
                    }
                }
                case 3 -> {
                    f.stack.add(1);
                    f.pc = 4;
                    description = "factorial(" + f.n + ") iconst_1: the result is 1.";
                }
                case 4 -> {
                    f.pc = 11;
                    description = "factorial(" + f.n + ") goto 17: skip to ireturn.";
                }
                case 5 -> {
                    f.stack.add(f.n);
                    f.pc = 6;
                    description = "factorial(" + f.n + ") iload_0: keep n on the stack for the later imul.";
                }
                case 6 -> {
                    f.stack.add(f.n);
                    f.pc = 7;
                    description = "factorial(" + f.n + ") iload_0: push n again, to compute n - 1.";
                }
                case 7 -> {
                    f.stack.add(1);
                    f.pc = 8;
                    description = "factorial(" + f.n + ") iconst_1: push 1.";
                }
                case 8 -> {
                    int b = pop(f);
                    int a = pop(f);
                    f.stack.add(a - b);
                    f.pc = 9;
                    description = "factorial(" + f.n + ") isub: pop " + a + " and " + b + ", push " + (a - b) + ".";
                }
                case 9 -> {
                    int arg = pop(f);
                    if (over) {
                        int r = factorial(arg);
                        f.stack.add(r);
                        f.pc = 10;
                        description = "factorial(" + f.n + ") invokestatic (stepped over): factorial(" + arg + ") = " + r
                                + ", push the result.";
                    } else {
                        f.waiting = true;
                        frames.add(new Frame(arg));
                        description = "factorial(" + f.n + ") invokestatic: push a new frame for factorial(" + arg + "); "
                                + "the caller keeps " + f.stack.get(f.stack.size() - 1) + " on its stack and waits.";
                    }
                }
                case 10 -> {
                    int b = pop(f);
                    int a = pop(f);
                    f.stack.add(a * b);
                    f.pc = 11;
                    description = "factorial(" + f.n + ") imul: pop " + a + " and " + b + ", push " + (a * b) + ".";
                }
                case 11 -> {
                    int r = pop(f);
                    frames.remove(frames.size() - 1);
                    if (frames.isEmpty()) {
                        done = true;
                        result = r;
                        description = "ireturn: factorial(" + start + ") returns " + r + "; the call stack is empty.";
                    } else {
                        Frame caller = top();
                        caller.stack.add(r);
                        caller.waiting = false;
                        caller.pc = 10;
                        description = "ireturn: factorial(" + f.n + ") returns " + r + "; caller factorial(" + caller.n
                                + ") pushes the result and resumes at imul.";
                    }
                }
                default -> {
                    return false;
                }
            }
            steps++;
            return true;
        }

        private static int factorial(int n) {
            return n <= 1 ? 1 : n * factorial(n - 1);
        }
    }

    private Sim sim;
    private JSpinner nSpinner;
    private JButton stepIntoButton;
    private JButton stepOverButton;
    private JButton runButton;
    private JButton resetButton;
    private JLabel progressLabel;
    private JTextArea descriptionArea;
    private SourceView sourceView;
    private BytecodeView bytecodeView;
    private FrameStackView frameView;
    private Timer timer;

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "--render".equals(args[0])) {
            renderPreviews(args[1]);
            return;
        }
        SwingUtilities.invokeLater(RecursionDemo::new);
    }

    /**
     * Headless helper: writes one PNG per interesting moment of factorial(3), which
     * is handy for the article figures and for checking the layout without a
     * display.
     */
    private static void renderPreviews(String dir) throws Exception {
        System.setProperty("java.awt.headless", "true");
        File out = new File(dir);
        out.mkdirs();
        Sim sim = new Sim(3);
        FrameStackView view = new FrameStackView();
        view.setSize(800, 700);

        render(view, sim, new File(out, "01-initial.png"));

        while (!sim.done && sim.frames.size() < 3) {
            sim.stepInto();
        }
        render(view, sim, new File(out, "02-deepest.png"));

        while (!sim.done && !(sim.frames.size() == 1 && sim.top().stack.size() == 2)) {
            sim.stepInto();
        }
        render(view, sim, new File(out, "03-unwind.png"));

        while (!sim.done) {
            sim.stepInto();
        }
        render(view, sim, new File(out, "04-done.png"));
        System.out.println("rendered to " + out.getAbsolutePath());
    }

    private static void render(FrameStackView view, Sim sim, File file) throws Exception {
        view.set(sim);
        int scale = 2;
        BufferedImage img = new BufferedImage(800 * scale, 700 * scale, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.scale(scale, scale);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 800, 700);
        view.paint(g);
        g.dispose();
        int top = Math.max(0, view.contentTop());
        int bottom = Math.min(700, view.contentBottom());
        ImageIO.write(img.getSubimage(0, top * scale, 800 * scale, (bottom - top) * scale),
                "png", file);
    }

    private RecursionDemo() {
        createAndShowGui();
    }

    private void createAndShowGui() {
        JFrame frame = new JFrame("JVM recursion demo — factorial(n) call stack");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLayout(new BorderLayout());

        JPanel control = new JPanel();
        control.setLayout(new BoxLayout(control, BoxLayout.Y_AXIS));
        control.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        nSpinner = new JSpinner(new SpinnerNumberModel(3, 1, 5, 1));
        JSpinner.DefaultEditor nEditor = (JSpinner.DefaultEditor) nSpinner.getEditor();
        nEditor.getTextField().setColumns(3);
        nEditor.getTextField().addActionListener(e -> resetDemo());

        nSpinner.setToolTipText("n must be between 1 and 5");

        JButton applyButton = new JButton("Apply");
        applyButton.setToolTipText("Re-simulate with the new n (1-5); the call stack resets");
        applyButton.addActionListener(e -> resetDemo());

        JPanel argGroup = new JPanel();
        argGroup.setBorder(BorderFactory.createEtchedBorder());
        argGroup.add(new JLabel("n (1-5) ="));
        argGroup.add(nSpinner);
        argGroup.add(applyButton);

        control.add(row("argument", DEMO_COLOR, argGroup));

        stepIntoButton = new JButton("Step into ▶");
        stepIntoButton.setFont(CODE_FONT);
        stepIntoButton.setToolTipText("Execute the next instruction; step into invokestatic calls");
        stepOverButton = new JButton("Step over");
        stepOverButton.setToolTipText("Step over invokestatic: evaluate the call without entering the callee");
        runButton = new JButton("Run");
        resetButton = new JButton("Reset");
        progressLabel = new JLabel();
        progressLabel.setFont(MONO);
        progressLabel.setForeground(MUTED);

        control.add(row("execution", DEMO_COLOR, stepIntoButton, stepOverButton, runButton, resetButton,
                progressLabel));

        sourceView = new SourceView();
        bytecodeView = new BytecodeView();

        JPanel leftColumn = new JPanel();
        leftColumn.setLayout(new BoxLayout(leftColumn, BoxLayout.Y_AXIS));
        leftColumn.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        leftColumn.add(sourceView);
        leftColumn.add(bytecodeView);

        frameView = new FrameStackView();

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftColumn, frameView);
        split.setBorder(null);
        split.setContinuousLayout(true);
        split.setResizeWeight(0.38);

        descriptionArea = new JTextArea(3, 0);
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

        timer = new Timer(700, e -> doStepInto());
        stepIntoButton.addActionListener(e -> doStepInto());
        stepOverButton.addActionListener(e -> doStepOver());
        runButton.addActionListener(e -> startRun());
        resetButton.addActionListener(e -> resetDemo());
        resetDemo();

        frame.setSize(1400, 880);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        split.setDividerLocation(0.36);
    }

    // ---- execution ----

    private void doStepInto() {
        if (sim.done || !sim.stepInto()) {
            timer.stop();
        }
        refreshView();
    }

    private void doStepOver() {
        if (sim.done || !sim.stepOver()) {
            timer.stop();
        }
        refreshView();
    }

    private void startRun() {
        if (sim.done) {
            return;
        }
        stepIntoButton.setEnabled(false);
        stepOverButton.setEnabled(false);
        runButton.setEnabled(false);
        timer.start();
    }

    private void resetDemo() {
        timer.stop();
        try {
            nSpinner.commitEdit();
        } catch (java.text.ParseException e) {
            // 输入框里不是合法数字时，沿用 spinner 的旧值
        }
        int n = ((Number) nSpinner.getValue()).intValue();
        sim = new Sim(n);
        stepIntoButton.setEnabled(true);
        stepOverButton.setEnabled(true);
        runButton.setEnabled(true);
        refreshView();
    }

    private void refreshView() {
        sourceView.setActiveLine(3);
        int pc = sim.done ? -1 : sim.top().pc;
        bytecodeView.setActiveInstruction(pc);
        frameView.set(sim);
        progressLabel.setText("   step " + sim.steps);
        descriptionArea.setText(sim.description);
        descriptionArea.setCaretPosition(0);
    }

    // ---- layout helpers ----

    private static JLabel rowCaption(String text, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(new Font(Font.SANS_SERIF, Font.ITALIC, 11));
        label.setForeground(color);
        label.setPreferredSize(new Dimension(96, 18));
        return label;
    }

    private static JPanel row(String caption, Color color, Component... items) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(rowCaption(caption, color));
        for (Component c : items) {
            p.add(c);
        }
        return p;
    }

    // ---- source panel ----

    private static final class SourceView extends JPanel {
        private static final String[] LINES = {
                "public class Factorial {",
                "    static int factorial(int n) {",
                "        return n <= 1 ? 1 : n * factorial(n - 1);",
                "    }",
                "}"
        };
        private static final int FIRST_LINE = 1;
        private int activeLine = 3;

        SourceView() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(480, 186));
            setMinimumSize(new Dimension(420, 186));
            setBorder(new TitledBorder("Factorial.java"));
        }

        void setActiveLine(int line) {
            activeLine = line;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int lineHeight = 26;
            int top = 10;
            for (int i = 0; i < LINES.length; i++) {
                int lineNo = FIRST_LINE + i;
                int y = top + i * lineHeight;
                if (lineNo == activeLine) {
                    g.setColor(HIGHLIGHT_BG);
                    g.fillRect(8, y - 3, getWidth() - 16, lineHeight);
                    g.setColor(CODE_COLOR);
                    g.fillRect(8, y - 3, 3, lineHeight);
                }
                g.setFont(MONO_SMALL);
                g.setColor(MUTED);
                String num = String.valueOf(lineNo);
                g.drawString(num, 26 - g.getFontMetrics().stringWidth(num), y + 15);

                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
                g.setColor(new Color(33, 33, 33));
                g.drawString(LINES[i], 44, y + 15);
            }

            g.setFont(SANS_SMALL);
            g.setColor(MUTED);
            g.drawString("recursive method: static int factorial(int n)", 44, top + LINES.length * lineHeight + 6);
        }
    }

    // ---- bytecode panel ----

    private static final class BytecodeView extends JPanel {
        private static final int ROW_H = 26;
        private int active = -1;

        BytecodeView() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(480, 360));
            setMinimumSize(new Dimension(420, 360));
            setBorder(new TitledBorder("bytecode — stack=3, locals=1, args_size=1"));
        }

        void setActiveInstruction(int index) {
            active = index;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int top = 8;
            for (int i = 0; i < BYTECODE.size(); i++) {
                Insn ins = BYTECODE.get(i);
                int y = top + i * ROW_H;
                if (i == active) {
                    g.setColor(HIGHLIGHT_BG);
                    g.fillRect(8, y, getWidth() - 16, ROW_H - 2);
                    g.setColor(CODE_COLOR);
                    g.fillRect(8, y, 3, ROW_H - 2);
                }

                g.setFont(MONO_SMALL);
                g.setColor(MUTED);
                g.drawString(String.valueOf(ins.offset()), 26, y + 18);

                g.setFont(CODE_FONT);
                g.setColor(i == active ? CODE_COLOR : new Color(33, 33, 33));
                g.drawString(ins.mnemonic(), 46, y + 18);

                g.setFont(SANS_SMALL);
                g.setColor(MUTED);
                g.drawString(ins.effect(), 168, y + 18);
            }

            g.setFont(SANS_SMALL);
            g.setColor(new Color(150, 150, 150));
            g.drawString("pc is per frame; after a return the caller resumes at imul", 46,
                    top + BYTECODE.size() * ROW_H + 16);
        }
    }

    // ---- frame stack panel ----

    private static final class FrameStackView extends JPanel {
        private static final int CARD_W = 620;
        private static final int CARD_H = 116;
        private static final int CARD_GAP = 10;

        private Sim sim;

        FrameStackView() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(800, 700));
            setMinimumSize(new Dimension(720, 660));
        }

        void set(Sim s) {
            sim = s;
            repaint();
        }

        /** The stack grows upward: the first frame sits at the bottom. */
        private int bottomY() {
            return getHeight() - 144;
        }

        private int topFrameY() {
            return bottomY() - (sim.frames.size() - 1) * (CARD_H + CARD_GAP);
        }

        private int titleY() {
            return sim.frames.isEmpty() ? 26 : Math.max(26, topFrameY() - 28);
        }

        /** Painted block, used to crop the headless exports. */
        int contentTop() {
            return sim == null || sim.frames.isEmpty() ? 0 : titleY() - 22;
        }

        int contentBottom() {
            return sim == null || sim.frames.isEmpty() ? 102 : bottomY() + CARD_H + 6;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (sim == null) {
                return;
            }

            g.setFont(MONO);
            g.setColor(MUTED);
            g.drawString(sim.done ? "call stack — empty" : "call stack — top frame is running", 30, titleY());

            int x = (getWidth() - CARD_W) / 2;
            int count = sim.frames.size();
            for (int i = 0; i < count; i++) {
                Frame f = sim.frames.get(i);
                int y = bottomY() - i * (CARD_H + CARD_GAP);
                paintFrame(g, x, y, f, i == count - 1);
            }

            if (sim.done) {
                int chipY = sim.frames.isEmpty() ? titleY() + 16 : bottomY() - CARD_H;
                g.setColor(new Color(232, 245, 233));
                g.fillRoundRect(x, chipY, CARD_W, 44, 12, 12);
                g.setColor(RETURN_COLOR);
                g.drawRoundRect(x, chipY, CARD_W, 44, 12, 12);
                g.setFont(MONO);
                g.drawString("main received factorial(" + sim.start + ") = " + sim.result
                        + "; call stack is empty", x + 16, chipY + 27);
            }

            g.setFont(SANS_SMALL);
            g.setColor(MUTED);
            g.drawString("each frame has its own local variable table (n) and operand stack", 30, 690);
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
            g.drawString("factorial(" + f.n + ")", x + 16, y + 26);

            g.setFont(SANS_SMALL);
            g.setColor(f.waiting ? MUTED : CODE_COLOR);
            String state = f.waiting ? "waiting for factorial(" + (f.n - 1) + ")" : "running";
            g.drawString(state, x + CARD_W - 16 - g.getFontMetrics().stringWidth(state), y + 26);

            g.setFont(SANS_SMALL);
            g.setColor(MUTED);
            g.drawString("local variable table", x + 16, y + 42);
            g.drawString("operand stack", x + 230, y + 42);

            // 局部变量表：一格一个 slot，画名字、值和 slot 编号
            g.setColor(VALUE_FILL);
            g.fillRect(x + 16, y + 46, 150, 40);
            g.setColor(GRID_LINE);
            g.drawRect(x + 16, y + 46, 150, 40);
            g.setFont(MONO);
            g.setColor(new Color(33, 33, 33));
            g.drawString("n", x + 26, y + 62);
            g.setFont(MONO_SMALL);
            g.setColor(MUTED);
            String type = "int";
            g.drawString(type, x + 158 - g.getFontMetrics().stringWidth(type), y + 62);
            g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 16));
            g.setColor(new Color(33, 33, 33));
            String nv = String.valueOf(f.n);
            g.drawString(nv, x + 91 - g.getFontMetrics().stringWidth(nv) / 2, y + 80);
            g.setFont(SANS_SMALL);
            g.setColor(MUTED);
            g.drawString("slot 0", x + 91 - g.getFontMetrics().stringWidth("slot 0") / 2, y + 100);

            // 操作数栈：竖着排，底在下，和第一篇的帧图一致
            for (int u = 0; u < 3; u++) {
                int cy = y + 46 + (2 - u) * 22;
                g.setColor(EMPTY_FILL);
                g.fillRect(x + 230, cy, 60, 20);
                g.setColor(GRID_LINE);
                g.drawRect(x + 230, cy, 60, 20);
                g.setFont(SANS_SMALL);
                g.setColor(MUTED);
                g.drawString("unit " + u, x + 296, cy + 14);
            }
            for (int u = 0; u < f.stack.size(); u++) {
                int cy = y + 46 + (2 - u) * 22;
                g.setColor(VALUE_FILL);
                g.fillRect(x + 230, cy, 60, 20);
                g.setColor(GRID_LINE);
                g.drawRect(x + 230, cy, 60, 20);
                g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
                g.setColor(new Color(33, 33, 33));
                String v = String.valueOf(f.stack.get(u));
                g.drawString(v, x + 260 - g.getFontMetrics().stringWidth(v) / 2, cy + 14);
            }

            g.setFont(MONO_SMALL);
            g.setColor(MUTED);
            g.drawString("depth " + f.stack.size() + " / 3  ·  pc " + f.pc, x + 340, y + 80);
        }
    }
}
