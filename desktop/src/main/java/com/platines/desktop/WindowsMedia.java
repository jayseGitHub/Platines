package com.platines.desktop;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * La session média de Windows ({@code SystemMediaTransportControls}) : les boutons d'un casque ou
 * d'un clavier arrivent par elle, sans les retirer aux autres programmes. Windows Runtime appelé
 * par l'accès natif de Java, sans bibliothèque ; les places et IID viennent des métadonnées de
 * Windows.
 */
public final class WindowsMedia {
  public enum Button {
    PLAY,
    PAUSE,
    NEXT,
    PREVIOUS
  }

  private static final String CONTROLS = "Windows.Media.SystemMediaTransportControls";
  private static final String IID_INTEROP = "ddb0472d-c911-4a1f-86d9-dc3d71a95f5a";
  private static final String IID_CONTROLS = "99fa3ff4-1742-42a6-902e-087d41f965ec";
  private static final String IID_PRESSED = "b7f47116-a56f-4dc8-9e11-92031f4a87c2";
  private static final int E_NOINTERFACE = 0x80004002;
  // MediaPlaybackStatus et MediaPlaybackType.
  private static final int PLAYING = 3, PAUSED = 4, MUSIC = 1;

  private final Linker linker = Linker.nativeLinker();
  private final Consumer<Button> onButton;
  // Un seul fil parle à Windows ; il reste entré dans Windows Runtime jusqu'à la fin.
  private final ExecutorService thread =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "platines-media");
            t.setDaemon(true);
            return t;
          });
  private MemorySegment controls;
  private Boolean playing;
  private String title, artist;

  /**
   * Ouvre la session pour la fenêtre Swing de ce programme, déjà affichée. Renvoie null ailleurs
   * que sur Windows, ou si Windows refuse : Platines marche alors sans.
   */
  public static WindowsMedia open(Consumer<Button> onButton) {
    if (!System.getProperty("os.name", "").startsWith("Windows")) return null;
    try {
      WindowsMedia media = new WindowsMedia(onButton);
      media.thread.submit(media::start).get(5, TimeUnit.SECONDS);
      return media;
    } catch (Exception | LinkageError e) {
      System.err.println("Boutons multimédia indisponibles : " + e);
      return null;
    }
  }

  private WindowsMedia(Consumer<Button> onButton) {
    this.onButton = onButton;
  }

  /** L'état à montrer à Windows ; sans effet s'il n'a pas changé. */
  public void show(boolean nowPlaying, String nowTitle, String nowArtist) {
    if (Objects.equals(playing, nowPlaying) && nowTitle.equals(title) && nowArtist.equals(artist))
      return;
    playing = nowPlaying;
    title = nowTitle;
    artist = nowArtist;
    thread.execute(
        () -> {
          try {
            publish(nowPlaying, nowTitle, nowArtist);
          } catch (RuntimeException e) {
            System.err.println("Session média : " + e);
          }
        });
  }

  // ---------- sur le fil « platines-media » ----------

  private Void start() {
    combase("RoInitialize", FunctionDescriptor.of(JAVA_INT, JAVA_INT), 1);
    try (Arena a = Arena.ofConfined()) {
      MemorySegment name = string(CONTROLS, a);
      MemorySegment out = a.allocate(ADDRESS);
      check(
          combase(
              "RoGetActivationFactory",
              FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
              name,
              guid(IID_INTEROP, a),
              out),
          "fabrique");
      // ISystemMediaTransportControlsInterop.GetForWindow
      MemorySegment found = a.allocate(ADDRESS);
      check(call(out.get(ADDRESS, 0), 6, window(a), guid(IID_CONTROLS, a), found), "GetForWindow");
      controls = found.get(ADDRESS, 0);
      check(call(controls, 11, (byte) 1), "IsEnabled");
      check(call(controls, 13, (byte) 1), "IsPlayEnabled");
      check(call(controls, 17, (byte) 1), "IsPauseEnabled");
      check(call(controls, 25, (byte) 1), "IsPreviousEnabled");
      check(call(controls, 27, (byte) 1), "IsNextEnabled");
      check(call(controls, 32, delegate(), a.allocate(JAVA_LONG)), "add_ButtonPressed");
    }
    return null;
  }

  private void publish(boolean nowPlaying, String nowTitle, String nowArtist) {
    check(call(controls, 7, nowPlaying ? PLAYING : PAUSED), "PlaybackStatus");
    try (Arena a = Arena.ofConfined()) {
      MemorySegment updater = out(controls, 8, a); // DisplayUpdater
      check(call(updater, 7, MUSIC), "Type");
      MemorySegment music = out(updater, 12, a); // MusicProperties
      setString(music, 7, nowTitle, a);
      setString(music, 11, nowArtist, a);
      check(call(updater, 17), "Update");
      call(music, 2);
      call(updater, 2);
    }
  }

  /** La fenêtre principale Swing de ce processus : une autre Platines peut être ouverte. */
  private MemorySegment window(Arena a) {
    SymbolLookup user32 = SymbolLookup.libraryLookup("user32.dll", Arena.global());
    MethodHandle find =
        linker.downcallHandle(
            user32.find("FindWindowExW").orElseThrow(),
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
    MethodHandle owner =
        linker.downcallHandle(
            user32.find("GetWindowThreadProcessId").orElseThrow(),
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
    MemorySegment type = a.allocateFrom("SunAwtFrame", StandardCharsets.UTF_16LE);
    MemorySegment pid = a.allocate(JAVA_INT);
    MemorySegment previous = MemorySegment.NULL;
    while (true) {
      previous = (MemorySegment) run(find, MemorySegment.NULL, previous, type, MemorySegment.NULL);
      if (previous.address() == 0) throw new IllegalStateException("fenêtre introuvable");
      run(owner, previous, pid);
      if (pid.get(JAVA_INT, 0) == ProcessHandle.current().pid()) return previous;
    }
  }

  // ---------- l'événement ButtonPressed ----------

  /**
   * Un objet COM écrit en Java : table [QueryInterface, AddRef, Release, Invoke], jamais libéré.
   */
  private MemorySegment delegate() {
    Arena g = Arena.global();
    MemorySegment table = g.allocate(ADDRESS, 4);
    FunctionDescriptor three = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS);
    FunctionDescriptor one = FunctionDescriptor.of(JAVA_INT, ADDRESS);
    table.setAtIndex(ADDRESS, 0, stub("queryInterface", three));
    table.setAtIndex(ADDRESS, 1, stub("reference", one));
    table.setAtIndex(ADDRESS, 2, stub("reference", one));
    table.setAtIndex(ADDRESS, 3, stub("pressed", three));
    MemorySegment object = g.allocate(ADDRESS);
    object.set(ADDRESS, 0, table);
    return object;
  }

  private MemorySegment stub(String method, FunctionDescriptor fd) {
    try {
      MethodHandle handle =
          MethodHandles.lookup()
              .findVirtual(WindowsMedia.class, method, fd.toMethodType())
              .bindTo(this);
      return linker.upcallStub(handle, fd, Arena.global());
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  // Les trois suivantes sont appelées par Windows : rien ne doit remonter jusqu'à lui.
  @SuppressWarnings("unused")
  private int queryInterface(MemorySegment self, MemorySegment iid, MemorySegment result) {
    try {
      byte[] asked = iid.reinterpret(16).toArray(JAVA_BYTE);
      boolean known =
          java.util.Arrays.equals(asked, bytes(handlerIid()))
              || java.util.Arrays.equals(asked, bytes("00000000-0000-0000-c000-000000000046"))
              // IAgileObject : appelable depuis n'importe quel fil.
              || java.util.Arrays.equals(asked, bytes("94ea2b94-e9cc-49e0-c0ff-ee64ca8f5b90"));
      result.reinterpret(ADDRESS.byteSize()).set(ADDRESS, 0, known ? self : MemorySegment.NULL);
      return known ? 0 : E_NOINTERFACE;
    } catch (Throwable t) {
      return E_NOINTERFACE;
    }
  }

  @SuppressWarnings("unused")
  private int reference(MemorySegment self) {
    return 1;
  }

  @SuppressWarnings("unused")
  private int pressed(MemorySegment self, MemorySegment sender, MemorySegment args) {
    try (Arena a = Arena.ofConfined()) {
      MemorySegment value = a.allocate(JAVA_INT);
      check(call(args.reinterpret(ADDRESS.byteSize()), 6, value), "Button");
      // SystemMediaTransportControlsButton : Play 0, Pause 1, Next 6, Previous 7.
      Button button =
          switch (value.get(JAVA_INT, 0)) {
            case 0 -> Button.PLAY;
            case 1 -> Button.PAUSE;
            case 6 -> Button.NEXT;
            case 7 -> Button.PREVIOUS;
            default -> null;
          };
      if (button != null) onButton.accept(button);
    } catch (Throwable t) {
      System.err.println("Bouton multimédia : " + t);
    }
    return 0;
  }

  /**
   * IID de {@code TypedEventHandler<SystemMediaTransportControls, …ButtonPressedEventArgs>},
   * calculé comme Windows : UUID version 5 de la signature dans l'espace de noms des interfaces
   * paramétrées.
   */
  static String handlerIid() {
    String signature =
        "pinterface({9de1c534-6ae1-11e0-84e1-18a905bcc53f};rc("
            + CONTROLS
            + ";{"
            + IID_CONTROLS
            + "});rc("
            + CONTROLS
            + "ButtonPressedEventArgs;{"
            + IID_PRESSED
            + "}))";
    try {
      MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
      sha1.update(HexFormat.of().parseHex("11f47ad57b7342c0abae878b1e16adee"));
      byte[] h = sha1.digest(signature.getBytes(StandardCharsets.UTF_8));
      h[6] = (byte) ((h[6] & 0x0F) | 0x50);
      h[8] = (byte) ((h[8] & 0x3F) | 0x80);
      String x = HexFormat.of().formatHex(h, 0, 16);
      return String.join(
          "-",
          x.substring(0, 8),
          x.substring(8, 12),
          x.substring(12, 16),
          x.substring(16, 20),
          x.substring(20));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  // ---------- COM ----------

  /** Les 16 octets d'un GUID en mémoire : les trois premiers champs sont petit-boutistes. */
  static byte[] bytes(String guid) {
    ByteBuffer big = ByteBuffer.wrap(HexFormat.of().parseHex(guid.replace("-", "")));
    ByteBuffer out = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN);
    out.putInt(big.getInt()).putShort(big.getShort()).putShort(big.getShort());
    out.order(ByteOrder.BIG_ENDIAN).put(big);
    return out.array();
  }

  private static MemorySegment guid(String text, Arena a) {
    MemorySegment s = a.allocate(16, 4);
    s.copyFrom(MemorySegment.ofArray(bytes(text)));
    return s;
  }

  /** Une chaîne Windows Runtime (HSTRING), laissée au ramasse-miettes de Windows à la sortie. */
  private MemorySegment string(String text, Arena a) {
    MemorySegment out = a.allocate(ADDRESS);
    check(
        combase(
            "WindowsCreateString",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS),
            a.allocateFrom(text, StandardCharsets.UTF_16LE),
            text.length(),
            out),
        "chaîne");
    return out.get(ADDRESS, 0);
  }

  private void setString(MemorySegment object, int slot, String text, Arena a) {
    MemorySegment s = string(text, a);
    try {
      check(call(object, slot, s), "texte");
    } finally {
      combase("WindowsDeleteString", FunctionDescriptor.of(JAVA_INT, ADDRESS), s);
    }
  }

  private int combase(String name, FunctionDescriptor fd, Object... args) {
    SymbolLookup library = SymbolLookup.libraryLookup("combase.dll", Arena.global());
    return (int) run(linker.downcallHandle(library.find(name).orElseThrow(), fd), args);
  }

  /** La méthode à la place {@code slot} de la table virtuelle ; renvoie le HRESULT. */
  private int call(MemorySegment object, int slot, Object... args) {
    MemorySegment table = object.reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0);
    MemorySegment method =
        table.reinterpret((slot + 1) * ADDRESS.byteSize()).getAtIndex(ADDRESS, slot);
    MemoryLayout[] layouts = new MemoryLayout[args.length + 1];
    Object[] values = new Object[args.length + 1];
    layouts[0] = ADDRESS;
    values[0] = object;
    for (int i = 0; i < args.length; i++) {
      layouts[i + 1] =
          args[i] instanceof MemorySegment
              ? ADDRESS
              : args[i] instanceof Byte ? JAVA_BYTE : JAVA_INT;
      values[i + 1] = args[i];
    }
    return (int)
        run(linker.downcallHandle(method, FunctionDescriptor.of(JAVA_INT, layouts)), values);
  }

  private MemorySegment out(MemorySegment object, int slot, Arena a) {
    MemorySegment result = a.allocate(ADDRESS);
    check(call(object, slot, result), "accesseur " + slot);
    return result.get(ADDRESS, 0);
  }

  private static Object run(MethodHandle handle, Object... args) {
    try {
      return handle.invokeWithArguments(args);
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable t) {
      throw new IllegalStateException(t);
    }
  }

  private static void check(int hresult, String what) {
    if (hresult < 0)
      throw new IllegalStateException(what + " : HRESULT 0x" + Integer.toHexString(hresult));
  }
}
