package com.mongzera.grrstudio.gui;

import javax.swing.Icon;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Small vector icons drawn on the fly for the ribbon toolbar.
 */
public final class RibbonIcons {

    private static final Color BLUE = new Color(0x61AFEF);
    private static final Color GREEN = new Color(0x7EC699);
    private static final Color RED = new Color(0xE06C75);
    private static final Color AMBER = new Color(0xE5C07B);
    private static final Color GRAY = new Color(0xABB2BF);

    private RibbonIcons() {
    }

    public static Icon newFile() {
        return new PaintedIcon(g -> {
            g.setColor(GRAY);
            g.draw(new RoundRectangle2D.Float(3, 2, 9, 12, 2, 2));
            g.setColor(BLUE);
            g.drawLine(7, 6, 11, 6);
            g.drawLine(9, 4, 9, 8);
        });
    }

    public static Icon openFolder() {
        return new PaintedIcon(g -> {
            Path2D.Float folder = new Path2D.Float();
            folder.moveTo(1, 5);
            folder.lineTo(6, 5);
            folder.lineTo(7.5f, 7);
            folder.lineTo(15, 7);
            folder.lineTo(13.5f, 14);
            folder.lineTo(2.5f, 14);
            folder.closePath();

            g.setColor(AMBER);
            g.fill(folder);
            g.setColor(AMBER.darker());
            g.draw(folder);
        });
    }

    public static Icon save() {
        return new PaintedIcon(g -> {
            g.setColor(BLUE);
            g.fill(new RoundRectangle2D.Float(2, 2, 12, 12, 2, 2));

            g.setColor(new Color(0x2C313A));
            g.fillRect(5, 2, 6, 5);
            g.fillRect(4, 9, 8, 5);
        });
    }

    public static Icon saveAll() {
        return new PaintedIcon(g -> {
            g.setColor(GRAY);
            g.fill(new RoundRectangle2D.Float(5, 2, 9, 10, 2, 2));

            g.setColor(BLUE);
            g.fill(new RoundRectangle2D.Float(2, 5, 9, 9, 2, 2));

            g.setColor(new Color(0x2C313A));
            g.fillRect(4, 11, 5, 3);
        });
    }

    public static Icon build() {
        return new PaintedIcon(g -> {
            g.setColor(AMBER);
            g.rotate(Math.toRadians(-45), 8, 8);
            g.fill(new RoundRectangle2D.Float(7, 5, 3, 10, 1.5f, 1.5f));
            g.fill(new RoundRectangle2D.Float(3.5f, 3, 9, 3.5f, 1.5f, 1.5f));
        });
    }

    public static Icon upload() {
        return new PaintedIcon(g -> {
            g.setColor(GREEN);
            g.drawLine(8, 12, 8, 4);
            g.drawLine(8, 3, 4, 7);
            g.drawLine(8, 3, 12, 7);

            g.setColor(GRAY);
            g.drawLine(3, 14, 13, 14);
        });
    }

    public static Icon run() {
        return new PaintedIcon(g -> {
            Path2D.Float play = new Path2D.Float();
            play.moveTo(4, 2);
            play.lineTo(14, 8);
            play.lineTo(4, 14);
            play.closePath();

            g.setColor(GREEN);
            g.fill(play);
        });
    }

    public static Icon stop() {
        return new PaintedIcon(g -> {
            g.setColor(RED);
            g.fill(new RoundRectangle2D.Float(4, 4, 8, 8, 2, 2));
        });
    }

    public static Icon library() {
        return new PaintedIcon(g -> {
            g.setColor(BLUE);
            g.draw(new RoundRectangle2D.Float(2, 3, 12, 11, 2, 2));

            g.setColor(GRAY);
            g.drawLine(8, 5, 8, 13);
            g.drawLine(4, 6, 6, 6);
            g.drawLine(4, 8, 6, 8);
            g.drawLine(10, 6, 12, 6);
            g.drawLine(10, 8, 12, 8);
        });
    }

    public static Icon reload() {
        return new PaintedIcon(g -> {
            g.setColor(GRAY);
            g.draw(new Arc2D.Float(2, 2, 12, 12, 45, 280, Arc2D.OPEN));
            g.drawLine(12, 2, 12, 6);
            g.drawLine(12, 2, 8, 2);
        });
    }

    public static Icon restart() {
        return new PaintedIcon(g -> {
            g.setColor(AMBER);
            g.draw(new Arc2D.Float(2, 2, 12, 12, 45, 280, Arc2D.OPEN));
            g.drawLine(12, 2, 12, 6);
            g.drawLine(12, 2, 8, 2);

            g.setColor(GREEN);
            Path2D.Float play = new Path2D.Float();
            play.moveTo(6, 5);
            play.lineTo(11, 8);
            play.lineTo(6, 11);
            play.closePath();
            g.fill(play);
        });
    }

    @FunctionalInterface
    private interface Painter {
        void paint(Graphics2D g);
    }

    private record PaintedIcon(Painter painter) implements Icon {

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 16;
        }

        @Override
        public void paintIcon(Component component, Graphics graphics,
                              int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();

            try {
                g.translate(x, y);
                g.setRenderingHint(
                        RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON
                );
                g.setStroke(new BasicStroke(
                        1.4f,
                        BasicStroke.CAP_ROUND,
                        BasicStroke.JOIN_ROUND
                ));
                painter.paint(g);
            } finally {
                g.dispose();
            }
        }
    }
}
