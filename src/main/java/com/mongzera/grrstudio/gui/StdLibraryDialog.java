package com.mongzera.grrstudio.gui;

import com.mongzera.grrstudio.gui.editor.Editor;
import com.mongzera.grrstudio.stdlib.StandardLibrary;
import com.mongzera.grrstudio.stdlib.StandardLibrary.Declaration;
import com.mongzera.grrstudio.stdlib.StandardLibrary.Module;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.List;

/**
 * Browses the bundled GRRVM standard library: module descriptions, exported
 * declarations, a preview of the implementation stored under
 * {@code grrvm/std}, and a read-only editor tab at a chosen declaration.
 */
public final class StdLibraryDialog extends JDialog {

    private final Editor editor;

    private final JList<Module> moduleList = new JList<>();

    private final DefaultListModel<Declaration> declarations =
            new DefaultListModel<>();

    private final JList<Declaration> declarationList =
            new JList<>(declarations);

    private final JLabel description = new JLabel(" ");

    private final JTextArea sourceArea = new JTextArea();

    public StdLibraryDialog(Frame owner, Editor editor) {
        super(owner, "GRRVM Standard Library", true);

        this.editor = editor;

        setLayout(new BorderLayout(8, 8));

        add(createHeader(), BorderLayout.NORTH);
        add(createContent(), BorderLayout.CENTER);
        add(createButtons(), BorderLayout.SOUTH);

        moduleList.addListSelectionListener(
                e -> loadSelectedModule()
        );

        moduleList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    openSource(0);
                }
            }
        });

        declarationList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                Declaration selected = declarationList.getSelectedValue();

                if (e.getClickCount() == 2 && selected != null) {
                    openSource(selected.line());
                }
            }
        });

        moduleList.setSelectedIndex(0);

        setSize(760, 480);
        setLocationRelativeTo(owner);
    }

    private JComponent createHeader() {
        JLabel label = new JLabel(
                "<html>Bundled modules are imported with "
                        + "<code>import \"std/&lt;file&gt;.grrts\" as "
                        + "&lt;name&gt;;</code></html>"
        );

        label.setBorder(BorderFactory.createEmptyBorder(10, 12, 0, 12));

        return label;
    }

    private JComponent createContent() {
        moduleList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    JList<?> list,
                    Object value,
                    int index,
                    boolean selected,
                    boolean focus
            ) {
                super.getListCellRendererComponent(
                        list, value, index, selected, focus
                );

                Module module = (Module) value;

                setText(module.title());
                setToolTipText(module.importStatement());

                return this;
            }
        });

        JScrollPane modules = new JScrollPane(moduleList);
        modules.setPreferredSize(new Dimension(220, 0));

        declarationList.setFont(
                new Font(Font.MONOSPACED, Font.PLAIN, 12)
        );

        declarationList.setSelectionMode(
                ListSelectionModel.SINGLE_SELECTION
        );

        sourceArea.setEditable(false);
        sourceArea.setLineWrap(false);
        sourceArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        sourceArea.setTabSize(4);

        description.setBorder(
                BorderFactory.createEmptyBorder(0, 0, 6, 0)
        );

        JPanel declarationsPanel = new JPanel(new BorderLayout(0, 6));

        declarationsPanel.add(description, BorderLayout.NORTH);
        declarationsPanel.add(new JScrollPane(declarationList),
                BorderLayout.CENTER);

        JLabel hint = new JLabel(
                "Double-click a declaration to open it in the editor."
        );

        hint.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));

        declarationsPanel.add(hint, BorderLayout.SOUTH);

        JTabbedPane details = new JTabbedPane();

        details.addTab("Declarations", declarationsPanel);
        details.addTab("Source", new JScrollPane(sourceArea));

        JSplitPane split = new JSplitPane(
                JSplitPane.HORIZONTAL_SPLIT,
                modules,
                details
        );

        split.setResizeWeight(0);
        split.setDividerLocation(220);
        split.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));

        return split;
    }

    private JComponent createButtons() {
        JButton open = new JButton("Open Source");
        JButton copyImport = new JButton("Copy Import");
        JButton close = new JButton("Close");

        open.addActionListener(e -> openSource(0));
        copyImport.addActionListener(e -> copyImport());
        close.addActionListener(e -> dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));

        buttons.add(copyImport);
        buttons.add(open);
        buttons.add(close);

        buttons.setBorder(
                BorderFactory.createEmptyBorder(0, 12, 8, 12)
        );

        return buttons;
    }

    private void loadSelectedModule() {
        declarations.clear();

        Module module = moduleList.getSelectedValue();

        if (module == null) {
            description.setText(" ");
            sourceArea.setText("");
            return;
        }

        description.setText(module.description());

        try {
            List<Declaration> loaded = StandardLibrary
                    .declarations(module);

            for (Declaration declaration : loaded) {
                declarations.addElement(declaration);
            }

            // The preview is the resource text itself, not a reconstruction.
            sourceArea.setText(StandardLibrary.source(module));
            sourceArea.setCaretPosition(0);
        } catch (IOException e) {
            sourceArea.setText("");
            showError(e);
        }
    }

    private void openSource(int line) {
        Module module = moduleList.getSelectedValue();

        if (module == null) return;

        try {
            editor.openReadOnly(
                    StandardLibrary.materialize(module),
                    line
            );

            dispose();

        } catch (IOException e) {
            showError(e);
        }
    }

    private void copyImport() {
        Module module = moduleList.getSelectedValue();

        if (module == null) return;

        Toolkit.getDefaultToolkit()
                .getSystemClipboard()
                .setContents(
                        new StringSelection(module.importStatement()),
                        null
                );
    }

    private void showError(Exception e) {
        JOptionPane.showMessageDialog(
                this,
                e.getMessage(),
                "Standard Library",
                JOptionPane.ERROR_MESSAGE
        );
    }
}
