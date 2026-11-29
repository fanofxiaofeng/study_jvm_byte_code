import java.awt.BorderLayout;
import java.awt.Color;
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
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.TitledBorder;

/**
 * Step-by-step visualisation of JVMS 3.6 "Receiving Arguments" and 3.7 "Invoking Methods".
 *
 * <p>Run:
 * <pre>
 *   javac MethodCallDemo.java
 *   java MethodCallDemo
 * </pre>
 * Headless figure export for the article:
 * <pre>
 *   java MethodCallDemo --render img
 *   java MethodCallDemo --window img
 * </pre>
 *
 * <p>Structure of this file:
 * <ol>
 *   <li>colours, fonts and model records</li>
 *   <li>example construction: ShowCalls.java plus real javac 21 bytecode</li>
 *   <li>simulation: caller frame, callee frame and constant-pool resolution</li>
 *   <li>image export ({@code --render} / {@code --window})</li>
 *   <li>application state and controls</li>
 *   <li>the four view panels: source, instructions, frames, constant pool</li>
 * </ol>
 */
public class MethodCallDemo {

    // =====================================================================
    // 1. Visual language and model
    // =====================================================================

    private static final Color CODE_COLOR = new Color(21, 101, 192);
    private static final Color VALUE_FILL = new Color(232, 240, 254);
    private static final Color FRESH_FILL = new Color(66, 133, 244);
    private static final Color READ_COLOR = new Color(244, 180, 0);
    private static final Color READ_FILL = new Color(255, 243, 224);
    private static final Color EMPTY_FILL = new Color(250, 250, 250);
    private static final Color GRID_LINE = new Color(174, 180, 186);
    private static final Color MUTED = new Color(117, 117, 117);
    private static final Color RETURN_COLOR = new Color(46, 125, 50);
    private static final Color INK = new Color(33, 33, 33);
    private static final Color RESOLVE_COLOR = new Color(123, 31, 162);

    private static final Font CODE_FONT = new Font(Font.MONOSPACED, Font.BOLD, 13);
    private static final Font MONO = new Font(Font.MONOSPACED, Font.PLAIN, 12);
    private static final Font MONO_SMALL = new Font(Font.MONOSPACED, Font.PLAIN, 11);
    private static final Font SANS_SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 11);
    private static final Font SOURCE_FONT = new Font(Font.MONOSPACED, Font.PLAIN, 13);
    private static final Font SLOT_FONT = new Font(Font.MONOSPACED, Font.BOLD, 12);

    /** The instruction subset used by the demo, keyed by opcode. */
    private enum Op {
        ILOAD_0(0x1a, "iload_0", 1), ILOAD_1(0x1b, "iload_1", 1),
        ILOAD_2(0x1c, "iload_2", 1), ALOAD_0(0x2a, "aload_0", 1),
        BIPUSH(0x10, "bipush", 2),
        IADD(0x60, "iadd", 1), INVOKEVIRTUAL(0xb6, "invokevirtual", 3),
        INVOKESTATIC(0xb8, "invokestatic", 3), IRETURN(0xac, "ireturn", 1);

        final int code;
        final String mnemonic;
        final int length;

        Op(int code, String mnemonic, int length) {
            this.code = code;
            this.mnemonic = mnemonic;
            this.length = length;
        }

        boolean isInvoke() { return this == INVOKEVIRTUAL || this == INVOKESTATIC; }
    }

    /** A decoded instruction: offset, raw bytes, mnemonic, operand and effect. */
    private record Insn(int offset, Op op, String operand, String bytes, String effect) {
        String text() { return operand.isEmpty() ? op.mnemonic : op.mnemonic + " " + operand; }
    }

    /** Which instruction list an active row belongs to. */
    private record InsnRef(boolean callee, int index) {}

    /** Snapshot of one frame at one step. */
    private record FrameSnap(String name, String state, List<String> locals,
                             List<String> stack, int pc, int readSlot,
                             int writeSlot, boolean freshTop) {}

    /** One GUI step: active instruction, phase, frames and resolution state. */
    private record Step(InsnRef active, String phase, List<FrameSnap> frames,
                        boolean resolved, String description) {}

    /** Everything needed to render one example. */
    private record Example(int which, String label, String prefix,
                           List<String> cpLines, String cpTarget,
                           List<Insn> caller, List<Insn> callee, List<Step> steps,
                           int callerSourceLine, int calleeSourceLine, String footer) {}

    private static final int CALL_INSTANCE = 0;
    private static final int CALL_STATIC = 1;

    private static final String[] SOURCE_LINES = {
        "class ShowCalls {",
        "    int addTwo(int i, int j) {",
        "        return i + j;",
        "    }",
        "",
        "    static int addTwoStatic(int i, int j) {",
        "        return i + j;",
        "    }",
        "",
        "    int add12and13() {",
        "        return addTwo(12, 13);",
        "    }",
        "",
        "    static int add12and13Static() {",
        "        return addTwoStatic(12, 13);",
        "    }",
        "}"
    };

    // =====================================================================
    // 2. Example construction (bytecode verified with javac 21 / javap -v)
    // =====================================================================

    private static Example build(int which) {
        boolean instance = which == CALL_INSTANCE;
        List<Insn> caller = new ArrayList<>();
        List<Insn> callee = new ArrayList<>();
        List<String> cpLines = new ArrayList<>();
        String cpTarget;
        String label;

        if (instance) {
            label = "add12and13() — invokevirtual";
            caller.add(new Insn(0, Op.ALOAD_0, "", "2a", "push this (receiver)"));
            caller.add(new Insn(1, Op.BIPUSH, "12", "10 0c", "push 12"));
            caller.add(new Insn(3, Op.BIPUSH, "13", "10 0d", "push 13"));
            caller.add(new Insn(5, Op.INVOKEVIRTUAL, "#7", "b6 00 07", "resolve #7, call addTwo:(II)I"));
            caller.add(new Insn(8, Op.IRETURN, "", "ac", "return the int on the stack"));
            callee.add(new Insn(0, Op.ILOAD_1, "", "1b", "push i (slot 1)"));
            callee.add(new Insn(1, Op.ILOAD_2, "", "1c", "push j (slot 2)"));
            callee.add(new Insn(2, Op.IADD, "", "60", "i + j"));
            callee.add(new Insn(3, Op.IRETURN, "", "ac", "return 25 to the caller"));
            cpLines.add("#7  = Methodref  #8.#9    // ShowCalls.addTwo:(II)I");
            cpLines.add("#8  = Class      #10      // ShowCalls");
            cpLines.add("#9  = NameAndType #11:#12  // addTwo:(II)I");
            cpLines.add("#12 = Utf8       (II)I");
            cpTarget = "ShowCalls.addTwo:(II)I";
        } else {
            label = "add12and13Static() — invokestatic";
            caller.add(new Insn(0, Op.BIPUSH, "12", "10 0c", "push 12"));
            caller.add(new Insn(2, Op.BIPUSH, "13", "10 0d", "push 13"));
            caller.add(new Insn(4, Op.INVOKESTATIC, "#13", "b8 00 0d", "resolve #13, call addTwoStatic:(II)I"));
            caller.add(new Insn(7, Op.IRETURN, "", "ac", "return the int on the stack"));
            callee.add(new Insn(0, Op.ILOAD_0, "", "1a", "push i (slot 0)"));
            callee.add(new Insn(1, Op.ILOAD_1, "", "1b", "push j (slot 1)"));
            callee.add(new Insn(2, Op.IADD, "", "60", "i + j"));
            callee.add(new Insn(3, Op.IRETURN, "", "ac", "return 25 to the caller"));
            cpLines.add("#13 = Methodref  #8.#14   // ShowCalls.addTwoStatic:(II)I");
            cpLines.add("#8  = Class      #10      // ShowCalls");
            cpLines.add("#14 = NameAndType #15:#12 // addTwoStatic:(II)I");
            cpLines.add("#12 = Utf8       (II)I");
            cpTarget = "ShowCalls.addTwoStatic:(II)I";
        }

        String footer = instance
                ? "instance: this occupies caller slot 0; ref/12/13 become callee slots 0/1/2."
                : "static: no this is passed; 12/13 become callee slots 0/1.";

        return new Example(which, label, instance ? "add12and13" : "add12and13Static",
                List.copyOf(cpLines), cpTarget, List.copyOf(caller), List.copyOf(callee),
                buildSteps(which, caller, callee),
                instance ? 10 : 13, instance ? 1 : 5, footer);
    }

    // =====================================================================
    // 3. Simulation: caller frame, callee frame, resolution
    // =====================================================================

    private static List<Step> buildSteps(int which, List<Insn> caller, List<Insn> callee) {
        boolean instance = which == CALL_INSTANCE;
        List<Step> steps = new ArrayList<>();
        List<String> callerLocals = new ArrayList<>();
        if (instance) callerLocals.add("this");
        List<String> callerStack = new ArrayList<>();
        int callerPc = 0;
        boolean resolved = false;

        steps.add(new Step(null, "init", List.of(frameSnap(
                        instance ? "caller: add12and13() — running" : "caller: add12and13Static() — running",
                        "running", callerLocals, callerStack, callerPc, -1, -1, false)),
                false, instance
                        ? "调用者帧里只有 slot 0 的 this；操作数栈还是空的。"
                        : "静态方法没有 this，调用者帧的局部变量表一开始就是空的。"));

        for (int i = 0; i < caller.size(); i++) {
            Insn in = caller.get(i);
            int readSlot = -1;
            int writeSlot = -1;
            boolean fresh = false;
            switch (in.op()) {
                case ALOAD_0 -> {
                    callerStack.add("ref");
                    readSlot = 0;
                    fresh = true;
                }
                case BIPUSH -> {
                    callerStack.add(in.operand());
                    fresh = true;
                }
                case INVOKEVIRTUAL, INVOKESTATIC -> {
                    // Pop the arguments (and the receiver) into the new frame's locals.
                    List<String> calleeLocals = new ArrayList<>();
                    String b = callerStack.remove(callerStack.size() - 1);
                    String a = callerStack.remove(callerStack.size() - 1);
                    if (instance) {
                        callerStack.remove(callerStack.size() - 1);
                        calleeLocals.add("this");
                    }
                    calleeLocals.add(a);
                    calleeLocals.add(b);
                    resolved = true;
                    callerPc = in.offset() + in.op().length;
                    String callerName = instance ? "caller: add12and13() — paused" : "caller: add12and13Static() — paused";
                    FrameSnap callerFrame = frameSnap(callerName, "paused",
                            callerLocals, callerStack, callerPc, -1, -1, false);
                    FrameSnap calleeFrame = frameSnap(
                            instance ? "callee: addTwo(int,int) — created" : "callee: addTwoStatic(int,int) — created",
                            "created", calleeLocals, new ArrayList<>(), 0, -1, -1, true);
                    steps.add(new Step(new InsnRef(false, i), "invoke",
                            List.of(callerFrame, calleeFrame), true,
                            instance
                                    ? "invokevirtual #7：#7 不是对象里的偏移量，而是符号引用；解析后创建 addTwo 帧，ref/12/13 依次落到 slot 0/1/2。"
                                    : "invokestatic #13：解析符号引用后创建 addTwoStatic 帧，12/13 依次落到 slot 0/1；没有 this。"));
                    continue;
                }
                case IRETURN -> { continue; }  // handled after the callee returns
                default -> throw new IllegalStateException("unexpected caller op: " + in.op());
            }
            callerPc = in.offset() + in.op().length;
            steps.add(new Step(new InsnRef(false, i), "prepare",
                    List.of(frameSnap(instance ? "caller: add12and13() — running" : "caller: add12and13Static() — running",
                            "running", callerLocals, callerStack, callerPc, readSlot, writeSlot, fresh)),
                    false,
                    switch (in.op()) {
                        case ALOAD_0 -> "aload_0 把 slot 0 的 this 压栈，它就是接下来要传给 invokevirtual 的接收者。"
                                + (argsNote(which));
                        case BIPUSH -> "bipush " + in.operand() + " 把实参压栈；操作数是一个字节，指令占 2 个字节。";
                        default -> "";
                    }));
        }

        // Execute the callee frame.
        for (int i = 0; i < callee.size(); i++) {
            Insn in = callee.get(i);
            List<String> calleeLocals = instance
                    ? List.of("this", "12", "13")
                    : List.of("12", "13");
            List<String> calleeStack = new ArrayList<>();
            int readSlot = -1;
            boolean fresh = false;
            // Replay the callee stack up to this instruction.
            for (int j = 0; j < i; j++) {
                switch (callee.get(j).op()) {
                    case ILOAD_0, ILOAD_1, ILOAD_2 -> {
                        int slot = callee.get(j).op() == Op.ILOAD_0 ? 0
                                : callee.get(j).op() == Op.ILOAD_1 ? 1 : 2;
                        calleeStack.add(calleeLocals.get(slot));
                    }
                    case IADD -> {
                        String b = calleeStack.remove(calleeStack.size() - 1);
                        String a = calleeStack.remove(calleeStack.size() - 1);
                        calleeStack.add(String.valueOf(Integer.parseInt(a) + Integer.parseInt(b)));
                    }
                    default -> { }
                }
            }
            String callerName = instance ? "caller: add12and13() — paused" : "caller: add12and13Static() — paused";
            FrameSnap callerFrame = frameSnap(callerName, "paused",
                    callerLocals, callerStack, callerPc, -1, -1, false);

            switch (in.op()) {
                case ILOAD_0, ILOAD_1, ILOAD_2 -> {
                    readSlot = in.op() == Op.ILOAD_0 ? 0 : in.op() == Op.ILOAD_1 ? 1 : 2;
                    calleeStack.add(calleeLocals.get(readSlot));
                    fresh = true;
                }
                case IADD -> {
                    String b = calleeStack.remove(calleeStack.size() - 1);
                    String a = calleeStack.remove(calleeStack.size() - 1);
                    calleeStack.add(String.valueOf(Integer.parseInt(a) + Integer.parseInt(b)));
                    fresh = true;
                }
                case IRETURN -> {
                    String result = calleeStack.remove(calleeStack.size() - 1);
                    callerStack.add(result);
                    steps.add(new Step(new InsnRef(true, i), "callee-return",
                            List.of(frameSnap(instance ? "caller: add12and13() — resumed"
                                            : "caller: add12and13Static() — resumed",
                                    "resumed", callerLocals, callerStack,
                                    callerPc, -1, -1, true)),
                            true,
                            "ireturn 把 " + result + " 弹被调用者栈，再压回调用者栈；被调用帧已弹出，调用者从 pc = "
                                    + callerPc + " 继续。"));
                    continue;
                }
                default -> throw new IllegalStateException("unexpected callee op: " + in.op());
            }
            steps.add(new Step(new InsnRef(true, i), "callee",
                    List.of(callerFrame, frameSnap(
                            instance ? "callee: addTwo(int,int) — running" : "callee: addTwoStatic(int,int) — running",
                            "running", calleeLocals, calleeStack,
                            in.offset() + in.op().length, readSlot, -1, fresh)),
                    true, in.effect() + "（被调用帧有自己的局部变量表和操作数栈。）"));
        }

        // Caller returns the value to its own caller.
        Insn last = caller.get(caller.size() - 1);
        String result = callerStack.isEmpty() ? "25" : callerStack.remove(callerStack.size() - 1);
        steps.add(new Step(new InsnRef(false, caller.size() - 1), "caller-return",
                List.of(frameSnap(instance ? "caller: add12and13() — returned" : "caller: add12and13Static() — returned",
                        "returned", callerLocals, callerStack,
                        last.offset() + last.op().length, -1, -1, false)),
                true, "调用者的 ireturn 把 " + result + " 交给更上一层；本次演示的两层帧到此结束。"));

        return List.copyOf(steps);
    }

    private static String argsNote(int which) {
        return which == CALL_INSTANCE
                ? " 别忘了 `this` 是接收者，不是 Java 源码里的参数。"
                : "";
    }

    private static FrameSnap frameSnap(String name, String state, List<String> locals,
                                       List<String> stack, int pc, int readSlot,
                                       int writeSlot, boolean freshTop) {
        return new FrameSnap(name, state, List.copyOf(locals), List.copyOf(stack),
                pc, readSlot, writeSlot, freshTop);
    }

    // =====================================================================
    // 4. Image export
    // =====================================================================

    private static void renderPreviews(String dirName) throws Exception {
        File dir = new File(dirName);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("cannot create " + dir);

        Example instance = build(CALL_INSTANCE);
        render(instance, stepOfPhase(instance, "invoke"), CpView::new,
                new File(dir, "call-instance-cp.png"));
        render(instance, stepOfPhase(instance, "callee"), FrameView::new,
                new File(dir, "call-instance-frame.png"));
        render(instance, stepOfPhase(instance, "callee-return"), FrameView::new,
                new File(dir, "call-instance-return.png"));
        render(instance, 0, CpView::new,
                new File(dir, "call-instance-cp-before.png"));

        Example stat = build(CALL_STATIC);
        render(stat, stepOfPhase(stat, "invoke"), CpView::new,
                new File(dir, "call-static-cp.png"));
        render(stat, stepOfPhase(stat, "callee"), FrameView::new,
                new File(dir, "call-static-frame.png"));

        System.out.println("rendered to " + dir.getAbsolutePath());
    }

    private static int stepOfPhase(Example ex, String phase) {
        for (int i = 0; i < ex.steps().size(); i++) {
            if (ex.steps().get(i).phase().equals(phase)) return i;
        }
        throw new IllegalStateException("no step for phase " + phase);
    }

    private static void render(Example ex, int step, Supplier<JPanel> factory, File file)
            throws Exception {
        JPanel panel = factory.get();
        if (panel instanceof CpView cp) {
            cp.setExample(ex);
            cp.setStep(step);
        } else if (panel instanceof FrameView frames) {
            frames.setExample(ex);
            frames.setStep(step);
        }
        Dimension size = panel.getPreferredSize();
        panel.setSize(size);
        writePng(panel, size.width, size.height, file);
    }

    private static void writePng(JPanel panel, int width, int height, File file)
            throws Exception {
        int scale = 2;
        BufferedImage image = new BufferedImage(width * scale, height * scale,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(scale, scale);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width, height);
        panel.paint(g);
        g.dispose();
        ImageIO.write(image, "png", file);
    }

    // =====================================================================
    // 5. Application state and controls
    // =====================================================================

    private JFrame frame;
    private JComboBox<Example> methodBox;
    private JButton stepButton;
    private JButton runButton;
    private JLabel progressLabel;
    private JTextArea descriptionArea;
    private Timer timer;

    private SourceView sourceView;
    private InsnView insnView;
    private FrameView frameView;
    private CpView cpView;

    private Example example;
    private int stepIndex;
    private int speed = 480;

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "--render".equals(args[0])) {
            renderPreviews(args[1]);
            return;
        }
        if (args.length == 2 && "--window".equals(args[0])) {
            SwingUtilities.invokeLater(() -> {
                MethodCallDemo demo = new MethodCallDemo();
                demo.exportWindow(args[1]);
                demo.frame.dispose();
            });
            return;
        }
        SwingUtilities.invokeLater(MethodCallDemo::new);
    }

    private MethodCallDemo() {
        createAndShowGui();
    }

    private void createAndShowGui() {
        frame = new JFrame("JVM method call demo — JVMS 3.6 / 3.7: invokevirtual, invokestatic");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLayout(new BorderLayout());

        Example[] examples = {build(CALL_INSTANCE), build(CALL_STATIC)};
        methodBox = new JComboBox<>(examples);
        methodBox.setRenderer((list, value, index, selected, focus) -> {
            JLabel cell = new JLabel(value == null ? "" : value.label());
            cell.setFont(MONO);
            cell.setOpaque(true);
            cell.setBackground(selected ? VALUE_FILL : Color.WHITE);
            return cell;
        });

        stepButton = new JButton("Step ▶");
        stepButton.setFont(CODE_FONT);
        runButton = new JButton("Run");
        JButton resetButton = new JButton("Reset");
        progressLabel = new JLabel();
        progressLabel.setFont(MONO);
        progressLabel.setForeground(MUTED);

        JSlider speedSlider = new JSlider(150, 1400, speed);
        speedSlider.setPreferredSize(new Dimension(120, 24));
        speedSlider.addChangeListener(e -> {
            speed = speedSlider.getValue();
            timer.setDelay(speed);
        });

        JPanel control = new JPanel(new FlowLayout(FlowLayout.LEFT));
        control.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        control.add(new JLabel("method"));
        control.add(methodBox);
        control.add(stepButton);
        control.add(runButton);
        control.add(resetButton);
        control.add(new JLabel("  speed"));
        control.add(speedSlider);
        control.add(progressLabel);

        sourceView = new SourceView();
        insnView = new InsnView();
        frameView = new FrameView();
        cpView = new CpView();

        JPanel leftColumn = new JPanel();
        leftColumn.setLayout(new BoxLayout(leftColumn, BoxLayout.Y_AXIS));
        leftColumn.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        leftColumn.add(sourceView);
        leftColumn.add(insnView);

        JPanel rightColumn = new JPanel();
        rightColumn.setLayout(new BoxLayout(rightColumn, BoxLayout.Y_AXIS));
        rightColumn.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        rightColumn.add(cpView);
        rightColumn.add(frameView);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                scrollPane(leftColumn), scrollPane(rightColumn));
        split.setBorder(null);
        split.setContinuousLayout(true);
        split.setResizeWeight(0.46);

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

        timer = new Timer(speed, e -> doStep());
        stepButton.addActionListener(e -> doStep());
        runButton.addActionListener(e -> {
            if (timer.isRunning()) timer.stop();
            else timer.start();
        });
        resetButton.addActionListener(e -> resetDemo());
        methodBox.addActionListener(e -> applyExample((Example) methodBox.getSelectedItem()));

        applyExample(examples[0]);
        frame.setSize(1240, 1040);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    private void exportWindow(String dirName) {
        File dir = new File(dirName);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("cannot create " + dir);
        frame.setVisible(true);
        frame.doLayout();
        frame.validate();
        Dimension size = frame.getContentPane().getSize();
        BufferedImage image = new BufferedImage(size.width * 2, size.height * 2,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(2, 2);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, size.width, size.height);
        frame.getContentPane().paint(g);
        g.dispose();
        try {
            ImageIO.write(image, "png", new File(dir, "method-call-window.png"));
            System.out.println("rendered to " + new File(dir, "method-call-window.png").getAbsolutePath());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void applyExample(Example ex) {
        if (ex == null) return;
        example = ex;
        stepIndex = 0;
        timer.stop();
        updateAll();
    }

    private void resetDemo() {
        timer.stop();
        stepIndex = 0;
        updateAll();
    }

    private void doStep() {
        if (stepIndex >= example.steps().size() - 1) {
            timer.stop();
            return;
        }
        stepIndex++;
        if (stepIndex == example.steps().size() - 1) timer.stop();
        updateAll();
    }

    private void updateAll() {
        sourceView.setExample(example);
        sourceView.setStep(stepIndex);
        insnView.setExample(example);
        insnView.setStep(stepIndex);
        frameView.setExample(example);
        frameView.setStep(stepIndex);
        cpView.setExample(example);
        cpView.setStep(stepIndex);
        progressLabel.setText("step " + (stepIndex + 1) + " / " + example.steps().size());
        descriptionArea.setText(example.steps().get(stepIndex).description());
    }

    private static JScrollPane scrollPane(JPanel panel) {
        JScrollPane pane = new JScrollPane(panel);
        pane.setBorder(null);
        pane.getVerticalScrollBar().setUnitIncrement(16);
        return pane;
    }

    private static void drawText(Graphics g, String text, int x, int y, Color color, Font font) {
        g.setColor(color);
        g.setFont(font);
        g.drawString(text, x, y);
    }

    // =====================================================================
    // 6. View panels
    // =====================================================================

    /** ShowCalls.java with the active method's body highlighted. */
    private static final class SourceView extends JPanel {
        private Example ex;
        private int step;

        SourceView() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(500, 390));
            setBorder(new TitledBorder("ShowCalls.java — source"));
        }

        void setExample(Example ex) { this.ex = ex; repaint(); }
        void setStep(int step) { this.step = step; repaint(); }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Step active = ex.steps().get(step);
            boolean calleeActive = active.active() != null && active.active().callee();
            int highlight = calleeActive ? ex.calleeSourceLine() : ex.callerSourceLine();
            int y = 24;
            for (int i = 0; i < SOURCE_LINES.length; i++) {
                if (i == highlight) {
                    g.setColor(VALUE_FILL);
                    g.fillRect(6, y - 15, getWidth() - 16, 22);
                    g.setColor(CODE_COLOR);
                    g.fillRect(6, y - 15, 3, 22);
                }
                drawText(g, String.format("%2d", i + 1), 14, y, MUTED, MONO_SMALL);
                drawText(g, SOURCE_LINES[i], 44, y, INK, SOURCE_FONT);
                y += 21;
            }
            g.dispose();
        }
    }

    /** Decoded caller and callee bytecode. */
    private static final class InsnView extends JPanel {
        private Example ex;
        private int step;

        InsnView() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(500, 410));
            setBorder(new TitledBorder("javap -v — decoded instructions"));
        }

        void setExample(Example ex) { this.ex = ex; repaint(); }
        void setStep(int step) { this.step = step; repaint(); }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Step active = ex.steps().get(step);
            int y = drawList(g, "caller: " + ex.prefix() + "()", ex.caller(), 6, 22,
                    active.active() != null && !active.active().callee() ? active.active().index() : -1);
            drawList(g, "callee: " + (ex.which() == CALL_INSTANCE ? "addTwo" : "addTwoStatic") + "(int,int)",
                    ex.callee(), 6, y + 20,
                    active.active() != null && active.active().callee() ? active.active().index() : -1);
            g.dispose();
        }

        private int drawList(Graphics g, String title, List<Insn> insns, int x, int y, int active) {
            drawText(g, title, x + 4, y, CODE_COLOR, CODE_FONT);
            y += 22;
            int[] cols = {x + 8, x + 52, x + 112, x + 330};
            drawText(g, "pc", cols[0], y, MUTED, MONO_SMALL);
            drawText(g, "bytes", cols[1], y, MUTED, MONO_SMALL);
            drawText(g, "mnemonic", cols[2], y, MUTED, MONO_SMALL);
            drawText(g, "effect", cols[3], y, MUTED, MONO_SMALL);
            y += 8;
            for (int i = 0; i < insns.size(); i++) {
                Insn in = insns.get(i);
                y += 22;
                if (i == active) {
                    g.setColor(READ_FILL);
                    g.fillRect(x + 4, y - 15, getWidth() - x - 12, 20);
                    g.setColor(READ_COLOR);
                    g.fillRect(x + 4, y - 15, 3, 20);
                }
                drawText(g, String.valueOf(in.offset()), cols[0], y, INK, MONO);
                drawText(g, in.bytes(), cols[1], y, MUTED, MONO);
                drawText(g, in.text(), cols[2], y, i == active ? CODE_COLOR : INK, MONO);
                drawText(g, in.effect(), cols[3], y, MUTED, MONO_SMALL);
            }
            return y;
        }
    }

    /** Constant pool entry and its resolution state. */
    private static final class CpView extends JPanel {
        private Example ex;
        private int step;

        CpView() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(560, 230));
            setBorder(new TitledBorder("Run-time constant pool — symbolic reference"));
        }

        void setExample(Example ex) { this.ex = ex; repaint(); }
        void setStep(int step) { this.step = step; repaint(); }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Step active = ex.steps().get(step);
            drawText(g, "CONSTANT_Methodref (symbolic reference)", 18, 28, CODE_COLOR, CODE_FONT);
            int y = 56;
            for (String line : ex.cpLines()) {
                g.setColor(line.startsWith(ex.cpLines().get(0).substring(0, 5).trim())
                        ? READ_FILL : VALUE_FILL);
                g.fillRect(14, y - 15, getWidth() - 28, 22);
                drawText(g, line, 22, y, INK, MONO_SMALL);
                y += 27;
            }
            y += 8;
            if (active.resolved()) {
                g.setColor(RESOLVE_COLOR);
                g.fillRoundRect(16, y - 15, getWidth() - 32, 30, 10, 10);
                drawText(g, "resolved → " + ex.cpTarget(), 28, y + 4, Color.WHITE, SLOT_FONT);
                drawText(g, "运行时把 #index 解析成实际方法位置；编译器只写入符号引用。",
                        18, y + 40, MUTED, SANS_SMALL);
            } else {
                g.setColor(new Color(238, 238, 238));
                g.fillRoundRect(16, y - 15, getWidth() - 32, 30, 10, 10);
                drawText(g, "not resolved yet", 28, y + 4, MUTED, SLOT_FONT);
                drawText(g, "invoke 执行时才解析；#index 不是对象内部的偏移量。",
                        18, y + 40, MUTED, SANS_SMALL);
            }
            g.dispose();
        }
    }

    /** Caller frame and callee frame, side by side vertically. */
    private static final class FrameView extends JPanel {
        private Example ex;
        private int step;

        private static final int FRAME_H = 214;
        private static final int FRAME_GAP = 18;

        FrameView() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(560, 520));
            setBorder(new TitledBorder("Frames — locals (slot) and operand stack (unit)"));
        }

        void setExample(Example ex) { this.ex = ex; updatePreferredSize(); repaint(); }
        void setStep(int step) { this.step = step; updatePreferredSize(); repaint(); }

        private void updatePreferredSize() {
            int count = ex == null || step >= ex.steps().size()
                    ? 1 : ex.steps().get(step).frames().size();
            int h = 24 + count * FRAME_H + Math.max(0, count - 1) * FRAME_GAP + 44;
            setPreferredSize(new Dimension(560, h));
            revalidate();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Step active = ex.steps().get(step);
            List<FrameSnap> frames = active.frames();
            int totalH = frames.size() * FRAME_H + Math.max(0, frames.size() - 1) * FRAME_GAP;
            int y = Math.max(24, getHeight() - 40 - totalH);
            for (int i = frames.size() - 1; i >= 0; i--) {
                y = drawFrame(g, frames.get(i), 14, y, getWidth() - 28);
                y += FRAME_GAP;
            }
            drawText(g, ex.footer(), 18, getHeight() - 12, MUTED, SANS_SMALL);
            g.dispose();
        }

        private int drawFrame(Graphics g, FrameSnap f, int x, int y, int w) {
            int h = 214;
            g.setColor(new Color(250, 250, 250));
            g.fillRoundRect(x, y, w, h, 8, 8);
            g.setColor(GRID_LINE);
            g.drawRoundRect(x, y, w, h, 8, 8);
            boolean returned = f.state().contains("returned");
            g.setColor(returned ? RETURN_COLOR : CODE_COLOR);
            g.drawRoundRect(x, y, w, h, 8, 8);
            drawText(g, f.name(), x + 14, y + 24, returned ? RETURN_COLOR : CODE_COLOR, CODE_FONT);
            drawText(g, "state: " + f.state() + "   next pc = " + f.pc(),
                    x + 14, y + 43, MUTED, SANS_SMALL);

            int boxY = y + 58;
            drawText(g, "locals (slot)", x + 14, boxY, MUTED, SANS_SMALL);
            int bx = x + 14;
            for (int i = 0; i < f.locals().size(); i++) {
                boolean reading = i == f.readSlot();
                colorCell(g, bx, boxY + 10, 76, 34, f.locals().get(i), reading, false, false);
                drawText(g, "slot " + i, bx + 6, boxY + 10 + 48, MUTED, MONO_SMALL);
                bx += 86;
            }
            if (f.locals().isEmpty()) {
                drawText(g, "—", bx, boxY + 32, MUTED, MONO);
            }

            int stackY = boxY + 78;
            drawText(g, "operand stack (unit)", x + 14, stackY, MUTED, SANS_SMALL);
            bx = x + 14;
            for (int i = 0; i < f.stack().size(); i++) {
                boolean fresh = i == f.stack().size() - 1 && f.freshTop();
                colorCell(g, bx, stackY + 10, 76, 34, f.stack().get(i), false, fresh, false);
                drawText(g, "unit " + i, bx + 6, stackY + 10 + 48, MUTED, MONO_SMALL);
                bx += 86;
            }
            if (f.stack().isEmpty()) {
                drawText(g, "empty", bx, stackY + 32, MUTED, MONO);
            }
            return y + h;
        }

        private void colorCell(Graphics g, int x, int y, int w, int h, String text,
                               boolean read, boolean fresh, boolean unused) {
            g.setColor(read ? READ_FILL : fresh ? FRESH_FILL : VALUE_FILL);
            g.fillRect(x, y, w, h);
            g.setColor(read ? READ_COLOR : fresh ? CODE_COLOR : GRID_LINE);
            g.drawRect(x, y, w, h);
            drawText(g, text, x + 8, y + 23, INK, SLOT_FONT);
        }
    }
}
