import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.*;
import com.github.kwhat.jnativehook.GlobalScreen;
import com.github.kwhat.jnativehook.NativeHookException;
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener;
import com.github.kwhat.jnativehook.mouse.NativeMouseEvent;
import com.github.kwhat.jnativehook.mouse.NativeMouseListener;
import com.github.kwhat.jnativehook.mouse.NativeMouseWheelEvent;
import com.github.kwhat.jnativehook.mouse.NativeMouseWheelListener;

public class MoveMouse {
    private static final AtomicLong lastUserActivity = new AtomicLong(System.currentTimeMillis());
    private static final AtomicLong lastKeyboardActivity = new AtomicLong(0);
    private static final int INACTIVITY_THRESHOLD_MS = 5000;
    private static final int KEYBOARD_COOLDOWN_MS = 5000; // Pause after typing stops
    private static volatile boolean userInControl = false;
    private static final Random random = new Random();

    private static int screenWidth;
    private static int screenHeight;

    public static void main(String[] args) throws Exception {
        Robot robot = new Robot();

        Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
        screenWidth = screenSize.width;
        screenHeight = screenSize.height;

        startActivityMonitor();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                GlobalScreen.unregisterNativeHook();
            } catch (NativeHookException e) {
                System.err.println("Failed to unregister native hook: " + e.getMessage());
            }
            System.out.println("Shutting down...");
        }));

        System.out.println("Running... Any input to take control. Ctrl+C to stop.");

        Point current = MouseInfo.getPointerInfo().getLocation();

        while (true) {
            if (userInControl) {
                waitForInactivity();
                current = MouseInfo.getPointerInfo().getLocation();
            }

            // Don't move mouse if user is actively typing
            if (isUserTyping()) {
                sleepIfUserActive(200);
                continue;
            }

            List<Point> waypoints = generateRandomWaypoints(current, 3 + random.nextInt(4));

            for (Point next : waypoints) {
                if (userInControl || isUserTyping()) break;

                smoothMove(robot, current, next, 40 + random.nextInt(40));
                sleepIfUserActive(200 + random.nextInt(1000));
                current = next;
            }
        }
    }

    /**
     * Returns true if the user is currently typing or typed recently.
     * We wait for a cooldown after the last keypress before moving the mouse,
     * so we don't wake the cursor mid-sentence.
     */
    static boolean isUserTyping() {
        long lastKey = lastKeyboardActivity.get();
        if (lastKey == 0) return false; // Never typed
        return (System.currentTimeMillis() - lastKey) < KEYBOARD_COOLDOWN_MS;
    }

    static List<Point> generateRandomWaypoints(Point start, int count) {
        List<Point> points = new ArrayList<>();
        int margin = 100;
        int minX = margin, minY = margin;
        int maxX = screenWidth - margin, maxY = screenHeight - margin;

        Point last = start;
        for (int i = 0; i < count; i++) {
            int minJump = 150, maxJump = 500;
            int dx = (random.nextBoolean() ? 1 : -1) * (minJump + random.nextInt(maxJump - minJump));
            int dy = (random.nextBoolean() ? 1 : -1) * (minJump + random.nextInt(maxJump - minJump));

            int nx = Math.max(minX, Math.min(maxX, last.x + dx));
            int ny = Math.max(minY, Math.min(maxY, last.y + dy));

            last = new Point(nx, ny);
            points.add(last);
        }
        return points;
    }

    static void smoothMove(Robot robot, Point start, Point end, int steps) throws InterruptedException {
        int cpX = (start.x + end.x) / 2 + (random.nextInt(200) - 100);
        int cpY = (start.y + end.y) / 2 + (random.nextInt(200) - 100);
        int baseDelay = 8 + random.nextInt(10);

        for (int i = 0; i <= steps; i++) {
            // Bail out immediately if typing starts mid-move
            if (userInControl || isUserTyping()) return;

            double t = i / (double) steps;
            double eased = t < 0.5
                    ? 2 * t * t
                    : -1 + (4 - 2 * t) * t;

            double inv = 1 - eased;
            int x = (int) (inv * inv * start.x + 2 * inv * eased * cpX + eased * eased * end.x);
            int y = (int) (inv * inv * start.y + 2 * inv * eased * cpY + eased * eased * end.y);

            robot.mouseMove(x, y);

            if (random.nextInt(20) == 0) {
                Thread.sleep(baseDelay + random.nextInt(50));
            } else {
                Thread.sleep(baseDelay);
            }
        }
    }

    static void startActivityMonitor() {
        try {
            // Suppress JNativeHook's verbose logging
            java.util.logging.Logger logger = java.util.logging.Logger.getLogger(
                    GlobalScreen.class.getPackage().getName()
            );
            logger.setLevel(java.util.logging.Level.OFF);
            logger.setUseParentHandlers(false);

            GlobalScreen.registerNativeHook();

            GlobalScreen.addNativeKeyListener(new NativeKeyListener() {
                public void nativeKeyPressed(NativeKeyEvent e) {
                    lastUserActivity.set(System.currentTimeMillis());
                    lastKeyboardActivity.set(System.currentTimeMillis());
                    userInControl = true;
                }
                public void nativeKeyReleased(NativeKeyEvent e) {}
                public void nativeKeyTyped(NativeKeyEvent e) {}
            });

            GlobalScreen.addNativeMouseListener(new NativeMouseListener() {
                public void nativeMousePressed(NativeMouseEvent e) {
                    lastUserActivity.set(System.currentTimeMillis());
                    userInControl = true;
                }
                public void nativeMouseReleased(NativeMouseEvent e) {}
                public void nativeMouseClicked(NativeMouseEvent e) {}
            });

            GlobalScreen.addNativeMouseWheelListener(new NativeMouseWheelListener() {
                public void nativeMouseWheelMoved(NativeMouseWheelEvent e) {
                    lastUserActivity.set(System.currentTimeMillis());
                    userInControl = true;
                }
            });

        } catch (NativeHookException e) {
            System.err.println("Failed to register native hook: " + e.getMessage());
            System.exit(1);
        }

        // Raw mouse position poller (still needed for mouse movement detection)
        Thread poller = new Thread(() -> {
            Point last = MouseInfo.getPointerInfo().getLocation();
            while (true) {
                try {
                    Thread.sleep(50);
                    Point current = MouseInfo.getPointerInfo().getLocation();
                    if (!current.equals(last)) {
                        lastUserActivity.set(System.currentTimeMillis());
                        userInControl = true;
                        last = current;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
        poller.setDaemon(true);
        poller.start();
    }

    static void waitForInactivity() throws InterruptedException {
        while (true) {
            long elapsed = System.currentTimeMillis() - lastUserActivity.get();
            if (elapsed >= INACTIVITY_THRESHOLD_MS) {
                userInControl = false;
                return;
            }
            Thread.sleep(500);
        }
    }

    static void sleepIfUserActive(int ms) throws InterruptedException {
        int slept = 0;
        while (slept < ms) {
            if (userInControl || isUserTyping()) return;
            Thread.sleep(50);
            slept += 50;
        }
    }
}