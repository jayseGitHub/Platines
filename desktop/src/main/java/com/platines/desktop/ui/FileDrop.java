package com.platines.desktop.ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JViewport;
import javax.swing.TransferHandler;

/** Accepte les fichiers et dossiers glissés depuis l'explorateur. */
final class FileDrop extends TransferHandler {
  private final Consumer<List<Path>> onDrop;

  private FileDrop(Consumer<List<Path>> onDrop) {
    this.onDrop = onDrop;
  }

  /**
   * Installe la zone de dépôt sur toute la fenêtre. Les listes, la table et leurs zones de
   * défilement ont déjà un gestionnaire qui refuserait les fichiers : on le remplace.
   */
  static void install(JComponent root, Consumer<List<Path>> onDrop) {
    FileDrop handler = new FileDrop(onDrop);
    root.setTransferHandler(handler);
    cover(root, handler);
  }

  private static void cover(Component c, FileDrop handler) {
    if (c instanceof JTable
        || c instanceof JList
        || c instanceof JScrollPane
        || c instanceof JViewport) ((JComponent) c).setTransferHandler(handler);
    if (c instanceof Container box)
      for (Component child : box.getComponents()) cover(child, handler);
  }

  @Override
  public boolean canImport(TransferSupport support) {
    return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
  }

  @Override
  public boolean importData(TransferSupport support) {
    if (!canImport(support)) return false;
    try {
      List<?> files =
          (List<?>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
      onDrop.accept(files.stream().map(f -> ((File) f).toPath()).toList());
      return true;
    } catch (UnsupportedFlavorException | IOException e) {
      return false;
    }
  }
}
