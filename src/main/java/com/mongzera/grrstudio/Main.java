package com.mongzera.grrstudio;

import com.formdev.flatlaf.FlatDarculaLaf;
import com.mongzera.grrstudio.gui.GrrWindow;

import javax.swing.*;

public class Main {

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {

            FlatDarculaLaf.setup();

            GrrWindow window = new GrrWindow();
            window.setVisible(true);

            window.startSession();

        });
    }
}
