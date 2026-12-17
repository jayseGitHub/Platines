package com.platines.desktop.ui;

import com.platines.core.Output;
import com.platines.core.Output.Role;
import com.platines.desktop.AudioEngine;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

/** Choix des périphériques de sortie, de leur rôle et d'un éventuel retard. */
final class OutputsDialog {
  private OutputsDialog() {}

  /** Renvoie les sorties choisies, ou null si la personne annule. */
  static List<Output> ask(Component parent, List<Output> current) {
    Form form = new Form(AudioEngine.devices(), current);
    int answer =
        JOptionPane.showConfirmDialog(
            parent,
            form.panel,
            Texts.t("outputs.title"),
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE);
    return answer == JOptionPane.OK_OPTION ? form.chosen() : null;
  }

  /** Le contenu de la fenêtre, séparé pour pouvoir le tester sans l'ouvrir. */
  static final class Form {
    final JPanel panel = new JPanel(new GridBagLayout());
    private final List<String> devices;
    private final List<JCheckBox> boxes = new ArrayList<>();
    private final List<JComboBox<Role>> roles = new ArrayList<>();
    private final List<JSpinner> delays = new ArrayList<>();

    Form(List<String> available, List<Output> current) {
      GridBagConstraints c = new GridBagConstraints();
      c.insets = new Insets(4, 6, 4, 6);
      c.anchor = GridBagConstraints.WEST;
      c.gridy = 0;
      for (String h :
          new String[] {
            Texts.t("outputs.device"), Texts.t("outputs.role"), Texts.t("outputs.delay")
          }) panel.add(new JLabel(h), c);

      devices = new ArrayList<>(available);
      // Un périphérique choisi mais débranché reste visible, pour ne pas perdre son réglage.
      for (Output o : current) if (!devices.contains(o.device())) devices.add(o.device());
      for (String device : devices) {
        Output known =
            current.stream().filter(o -> o.device().equals(device)).findFirst().orElse(null);
        JCheckBox box =
            new JCheckBox(
                AudioEngine.isWindowsDefault(device)
                    ? Texts.t("outputs.windowsDefault", device)
                    : device,
                known != null);
        JComboBox<Role> role = new JComboBox<>(Role.values());
        role.setRenderer(
            new DefaultListCellRenderer() {
              @Override
              public Component getListCellRendererComponent(
                  JList<?> list, Object value, int index, boolean selected, boolean focus) {
                Object text = value == null ? "" : Texts.t("role." + ((Role) value).name());
                return super.getListCellRendererComponent(list, text, index, selected, focus);
              }
            });
        if (known != null) role.setSelectedItem(known.role());
        JSpinner delay =
            new JSpinner(new SpinnerNumberModel(known == null ? 0 : known.delayMs(), 0, 1000, 10));
        c.gridy++;
        panel.add(box, c);
        panel.add(role, c);
        panel.add(delay, c);
        boxes.add(box);
        roles.add(role);
        delays.add(delay);
      }
      c.gridwidth = 3;
      c.insets = new Insets(1, 6, 1, 6);
      // Lignes de texte simple : un label HTML se replie mot par mot dès que la place manque.
      String[] notes = {
        Texts.t("outputs.note1"), Texts.t("outputs.note2"), Texts.t("outputs.note3")
      };
      for (String line : notes) {
        c.gridy++;
        JLabel label = new JLabel(line);
        label.setForeground(new java.awt.Color(0x9a9a9a));
        panel.add(label, c);
      }
    }

    List<Output> chosen() {
      List<Output> out = new ArrayList<>();
      for (int i = 0; i < devices.size(); i++)
        if (boxes.get(i).isSelected())
          out.add(
              new Output(
                  devices.get(i),
                  (Role) roles.get(i).getSelectedItem(),
                  (Integer) delays.get(i).getValue()));
      return out;
    }
  }
}
