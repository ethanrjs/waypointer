package com.babbur.waypointer.screen;

import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.debug.DebugReportBuilder;
import com.babbur.waypointer.feedback.FeedbackClient;
import com.babbur.waypointer.feedback.FeedbackImage;
import com.babbur.waypointer.feedback.FeedbackImagePreview;
import com.babbur.waypointer.feedback.FeedbackQuota;
import com.babbur.waypointer.feedback.FeedbackSubmission;
import com.babbur.waypointer.util.Futures;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.util.FormattedCharSequence;
import com.babbur.waypointer.compat.InputCompat;
import com.babbur.waypointer.compat.ImageFilePicker;
import com.babbur.waypointer.screen.ui.RequestGate;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.Theme;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.SUCCESS;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.ui.Theme.WARNING;
import static com.babbur.waypointer.screen.GuiTokens.colored;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;
import static com.babbur.waypointer.screen.GuiTokens.styledCheckbox;

public final class FeedbackScreen extends Screen {
    private final Screen parent;
    private final ClientServices services;
    private final WaypointerConfig config;
    private final FeedbackClient client = new FeedbackClient();
    private final List<FeedbackImage> images = new ArrayList<>();
    private final List<BodyWidget> bodyWidgets = new ArrayList<>();
    private final List<Caption> captions = new ArrayList<>();
    private final List<ImageTile> imageTiles = new ArrayList<>();
    private final Map<FeedbackImage, FeedbackImagePreview> imagePreviews = new IdentityHashMap<>();
    private final FeedbackQuota quota = FeedbackQuota.shared();
    private Category category = Category.COMMENT;
    private String message = "";
    private boolean anonymize = true;
    private boolean includeDebug;
    private DebugReportBuilder.FeedbackSnapshot snapshot;
    private boolean busy;
    private boolean sent;
    private boolean rebuild;
    private String status = "";
    private final ScrollState scroll = new ScrollState();
    private int left;
    private int formWidth;
    private int bottom;
    private int cursor;
    private int footerY;
    private Button sendButton;
    private List<FormattedCharSequence> statusLines = List.of();
    private List<FormattedCharSequence> footnoteLines = List.of();
    private final RequestGate pickerRequests = new RequestGate();
    private final RequestGate captureRequests = new RequestGate();
    private static final int TOP = 30;
    private static final int LINE_H = Theme.LINE_H_LOOSE;
    private static final int SCROLL_PER_NOTCH = 24;

    enum Category {
        COMMENT("comment", "general", "[Comment] "),
        BUG("bug", "bug", "");

        final String key;
        final String wireType;
        final String prefix;

        Category(String key, String wireType, String prefix) {
            this.key = key;
            this.wireType = wireType;
            this.prefix = prefix;
        }
    }

    private record BodyWidget(AbstractWidget widget, int y) {}
    /** A caption, already wrapped to the form width. */
    private record Caption(List<FormattedCharSequence> lines, int x, int y, int color) {}
    private record ImageTile(FeedbackImage image, int x, int y, int width, int height) {}

    public FeedbackScreen(Screen parent, ClientServices services) {
        super(tr("title"));
        this.parent = parent;
        this.services = services;
        this.config = services.config();
    }

    static Component tr(String key, Object... args) {
        return Component.translatable("waypointer.screen.feedback." + key, args);
    }

    @Override
    protected void init() {
        pickerRequests.activate();
        captureRequests.activate();
        bodyWidgets.clear();
        captions.clear();
        imageTiles.clear();
        formWidth = Math.min(450, Math.max(180, width - 32));
        left = (width - formWidth) / 2;
        footnoteLines = font.split(emailFootnote(), formWidth);
        statusLines = status.isEmpty() ? List.of() : font.split(Component.literal(status), formWidth);
        footerY = height - 36 - footnoteLines.size() * LINE_H;
        int statusHeight = status.isEmpty() ? 0 : Math.min(3, statusLines.size()) * LINE_H + 6;
        bottom = footerY - statusHeight - 8;
        cursor = 0;
        int half = (formWidth - GAP) / 2;
        Category[] categories = Category.values();
        int column = (formWidth - GAP * (categories.length - 1)) / categories.length;
        for (int i = 0; i < categories.length; i++) {
            Category option = categories[i];
            int x = left + i * (column + GAP);
            int w = i == categories.length - 1 ? formWidth - i * (column + GAP) : column;
            button(x, cursor, w, tr(option.key), () -> chooseCategory(option));
            if (option == category) {
                bodyWidgets.getLast().widget().setMessage(
                        colored(tr(option.key), ACCENT));
            }
        }
        cursor += 28;
        int remaining = quota.remainingToday();
        if (remaining == 0) {
            caption(tr("quota.exhausted",
                    FeedbackQuota.DAILY_LIMIT), WARNING);
        } else {
            caption(tr("quota", remaining, FeedbackQuota.DAILY_LIMIT), TEXT_DIM);
        }
        caption(tr("message"), TEXT);
        MultiLineEditBox box = MultiLineEditBox.builder().setX(left).setY(TOP + cursor)
                .setPlaceholder(tr("message.hint"))
                .build(font, formWidth, 80, tr("message"));
        box.setCharacterLimit(messageLimit());
        box.setValue(message);
        box.setValueListener(value -> { message = value; updateSend(); });
        body(box, cursor);
        cursor += 90;
        int addWidth = Math.min(110, formWidth / 3);
        button(left, cursor, addWidth, tr("images.add"), this::chooseImage);
        bodyWidgets.getLast().widget().active = !busy && !sent && images.size() < FeedbackSubmission.MAX_IMAGES;
        List<FormattedCharSequence> imageLimit = font.split(tr("images.help"), formWidth - addWidth - GAP);
        captions.add(new Caption(imageLimit, left + addWidth + GAP, cursor + 5, TEXT_DIM));
        cursor += Math.max(26, imageLimit.size() * LINE_H + 10);
        int tileWidth = (formWidth - 3 * GAP) / 4;
        int tileHeight = Math.min(64, tileWidth);
        for (int i = 0; i < images.size(); i++) {
            int index = i;
            FeedbackImage image = images.get(i);
            int tileX = left + i * (tileWidth + GAP);
            imageTiles.add(new ImageTile(image, tileX, cursor, tileWidth, tileHeight));
            button(tileX, cursor + tileHeight + 4, tileWidth, tr("remove"), () -> {
                if (!images.remove(image)) return;
                FeedbackImagePreview preview = imagePreviews.remove(image);
                if (preview != null) preview.close();
                rebuild = true;
            });
            bodyWidgets.getLast().widget().setTooltip(Tooltip.create(tr("images.item",
                    i + 1, (image.size() + 1023) / 1024)));
        }
        if (!images.isEmpty()) cursor += tileHeight + BTN_H + 12;
        if (category == Category.BUG) {
            checkbox(tr("debug"), includeDebug, value -> {
                includeDebug = value;
                if (value && snapshot == null) capture();
                if (!value) snapshot = null;
                rebuild = true;
            }, true);
            if (includeDebug) {
                checkbox(tr("anonymize"), anonymize,
                        value -> { anonymize = value; rebuild = true; }, true);
                button(left, cursor, half, tr("debug.preview"), () -> {
                    if (snapshot != null) MinecraftCompat.setScreen(minecraft,
                            new FeedbackReportPreviewScreen(this, snapshot.report(anonymize)));
                });
                button(left + half + GAP, cursor, half, tr("debug.refresh"), this::capture);
                cursor += 28;
            }
        }
        if (includeDebug) caption(images.isEmpty()
                ? tr("privacy.no_images")
                : tr("privacy"), TEXT_DIM);
        caption(tr("network"), TEXT_MUTED);
        if (!images.isEmpty()) caption(tr("images.privacy"), TEXT_MUTED);
        scroll.setBounds(bottom - TOP, cursor);
        positionBody();
        addRenderableWidget(styledButton(left, height - 28, half, BTN_H,
                Component.translatable("gui.back"), b -> onClose(), null));
        sendButton = addRenderableWidget(styledButton(left + half + GAP, height - 28, half, BTN_H,
                tr("send"), b -> send(), null));
        updateSend();
    }

    private void chooseCategory(Category next) {
        if (category == next) return;
        category = next;
        includeDebug = category == Category.BUG;
        snapshot = null;
        if (includeDebug) { anonymize = true; capture(); }
        rebuild = true;
    }

    private int messageLimit() {
        int longestPrefix = 0;
        for (Category option : Category.values()) longestPrefix = Math.max(longestPrefix, option.prefix.length());
        return FeedbackSubmission.MAX_MESSAGE - longestPrefix;
    }

    private void caption(Component text, int color) {
        List<FormattedCharSequence> wrapped = font.split(text, formWidth);
        captions.add(new Caption(wrapped, left, cursor, color));
        cursor += wrapped.size() * LINE_H + 5;
    }

    private void checkbox(Component label, boolean selected, Consumer<Boolean> changed, boolean enabled) {
        var check = styledCheckbox(left, TOP + cursor, 18, label, selected, changed, Tooltip.create(label));
        check.active = enabled && !busy;
        body(check, cursor);
        List<FormattedCharSequence> wrapped = font.split(label, formWidth - 24);
        captions.add(new Caption(wrapped, left + 24, cursor + 4, TEXT));
        cursor += Math.max(25, wrapped.size() * LINE_H + 8);
    }

    private void button(int x, int y, int w, Component label, Runnable action) {
        var button = styledButton(x, TOP + y, w, BTN_H, label, b -> action.run(), null);
        button.active = !busy && !sent;
        body(button, y);
    }

    private void body(AbstractWidget widget, int y) {
        if (busy || sent) widget.active = false;
        bodyWidgets.add(new BodyWidget(widget, y));
        // Input only: the form draws its rows itself, inside the scissor that clips them.
        addWidget(widget);
    }

    private void positionBody() {
        for (BodyWidget row : bodyWidgets) {
            AbstractWidget widget = row.widget();
            widget.setY(TOP + row.y() - scroll.offset());
            // A row cut by the edge stays, clipped; one hidden outright would blink out whole.
            widget.visible = widget.getY() + widget.getHeight() > TOP && widget.getY() < bottom;
        }
    }

    /**
     * Reads live state now and assembles the report off the client thread: scanning the log,
     * encoding routes and anonymizing take long enough to drop frames.
     */
    private void capture() {
        long ticket = captureRequests.next();
        snapshot = null;
        status = "";
        rebuild = true;
        CompletableFuture<DebugReportBuilder.FeedbackSnapshot> pending;
        try {
            pending = DebugReportBuilder.feedbackSnapshotAsync(minecraft, services);
        } catch (RuntimeException e) {
            captureFailed();
            return;
        }
        pending.whenComplete((captured, error) -> minecraft.execute(() -> {
            // Dropped when the form was closed, a newer capture replaced this one, or the box was unticked.
            if (!captureRequests.accepts(ticket) || !includeDebug) return;
            if (error != null) {
                captureFailed();
                return;
            }
            // No rebuild: the form looks the same, and one would take the caret out of the message box.
            snapshot = captured;
            updateSend();
        }));
    }

    private void captureFailed() {
        snapshot = null;
        includeDebug = false;
        status = tr("capture.failed").getString();
        rebuild = true;
    }

    private void chooseImage() {
        if (busy || sent || images.size() >= FeedbackSubmission.MAX_IMAGES) return;
        busy = true;
        freezeDraft();
        long ticket = pickerRequests.next();
        ImageFilePicker.open(tr("images.picker").getString(),
                List.of("png", "jpg", "jpeg"), "PNG / JPEG").whenComplete((path, failure) -> {
            busy = false;
            // A pick that lands after the form was closed is dropped; init() rebuilds an editable form.
            if (!pickerRequests.accepts(ticket)) return;
            if (failure != null) {
                status = tr("images.picker.failed").getString();
                rebuild = true;
            } else if (path != null) attachImage(path);
            else rebuild = true;
        });
    }

    private void attachImage(String path) {
        busy = true;
        freezeDraft();
        status = tr("images.loading").getString();
        rebuild = true;
        CompletableFuture.supplyAsync(() -> {
            try { return FeedbackImage.read(Path.of(path)); }
            catch (Exception e) { throw new CompletionException(e); }
        }).whenComplete((image, error) -> minecraft.execute(() -> {
            busy = false;
            if (error != null) {
                status = Futures.unwrap(error) instanceof FeedbackImage.RejectedImageException rejected
                        ? rejected.getMessage() : tr("images.failed").getString();
            }
            else if (images.stream().mapToLong(FeedbackImage::size).sum() + image.size() > FeedbackSubmission.MAX_TOTAL_IMAGE_BYTES)
                status = tr("images.total").getString();
            else { images.add(image); status = ""; }
            rebuild = true;
        }));
    }

    private void updateSend() {
        if (sendButton == null) return;
        sendButton.active = !busy && !sent && !message.isBlank() && !quota.exhausted()
                && message.length() <= messageLimit() && (!includeDebug || snapshot != null);
        sendButton.setMessage(busy ? tr("sending") : sent
                ? tr("sent") : tr("send"));
    }

    private void send() {
        if (busy || sent || sendButton == null || !sendButton.active) return;
        FeedbackSubmission submission;
        try {
            submission = new FeedbackSubmission(category.wireType, category.prefix + message, true, "",
                    includeDebug && snapshot != null ? snapshot.report(anonymize) : "",
                    includeDebug && anonymize, images);
        } catch (IllegalArgumentException e) { status = e.getMessage(); rebuild = true; return; }
        busy = true;
        freezeDraft();
        status = tr("uploading").getString();
        rebuild = true;
        client.send(submission).whenComplete((ignored, error) -> minecraft.execute(() -> {
            busy = false;
            sent = error == null;
            if (sent) {
                quota.recordSend();
                status = tr("success").getString();
            }
            else {
                Throwable cause = Futures.unwrap(error);
                status = cause instanceof IllegalStateException ? cause.getMessage()
                        : tr("failed").getString();
            }
            rebuild = true;
        }));
    }

    @Override public void tick() {
        if (rebuild) { rebuild = false; rebuildWidgets(); }
    }

    private void freezeDraft() {
        for (BodyWidget row : bodyWidgets) row.widget().active = false;
        setFocused(null);
        updateSend();
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.y() >= TOP && event.y() < bottom) return super.mouseClicked(event, doubleClick);
        // The part of a row the scissor cuts off must not take a click meant for what is drawn there.
        for (BodyWidget row : bodyWidgets) row.widget().visible = false;
        try {
            return super.mouseClicked(event, doubleClick);
        } finally {
            positionBody();
        }
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (y >= TOP && y < bottom && super.mouseScrolled(x, y, horizontal, vertical)) return true;
        if (scroll.scroll(vertical, SCROLL_PER_NOTCH)) positionBody();
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputCompat.KEY_TAB) {
            List<AbstractWidget> controls = children().stream()
                    .filter(child -> child instanceof AbstractWidget)
                    .map(child -> (AbstractWidget) child).filter(widget -> widget.active).toList();
            if (!controls.isEmpty()) {
                int direction = (event.modifiers() & InputCompat.MOD_SHIFT) != 0 ? -1 : 1;
                int index = controls.indexOf(getFocused());
                if (index < 0 && direction < 0) index = 0;
                AbstractWidget next = controls.get(Math.floorMod(index + direction, controls.size()));
                for (BodyWidget row : bodyWidgets) {
                    if (row.widget() != next) continue;
                    scroll.ensureVisible(row.y(), row.y() + next.getHeight());
                    positionBody();
                    break;
                }
                setFocused(next);
                return true;
            }
        }
        if (event.key() == InputCompat.KEY_PAGE_DOWN
                || event.key() == InputCompat.KEY_PAGE_UP) {
            scroll.setOffset(scroll.offset() + (event.key() == InputCompat.KEY_PAGE_DOWN ? bottom - TOP : TOP - bottom));
            positionBody();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, Surfaces.translucent(SURFACE));
        g.text(font, getTitle(), left, 10, TEXT, false);
        g.enableScissor(left, TOP, left + formWidth, bottom);
        for (Caption caption : captions) {
            int y = TOP + caption.y() - scroll.offset();
            for (FormattedCharSequence line : caption.lines()) {
                g.text(font, line, caption.x(), y, caption.color(), false);
                y += LINE_H;
            }
        }
        for (ImageTile tile : imageTiles) {
            int y = TOP + tile.y() - scroll.offset();
            if (y + tile.height() <= TOP || y >= bottom) continue;
            imagePreviews.computeIfAbsent(tile.image(), FeedbackImagePreview::new)
                    .render(g, tile.x(), y, tile.width(), tile.height());
        }
        for (BodyWidget row : bodyWidgets) row.widget().extractRenderState(g, mouseX, mouseY, partial);
        g.disableScissor();
        scroll.drawBar(g, left + formWidth + 4 + ScrollState.BAR_W, TOP, bottom - TOP, false);
        int y = bottom + 4;
        for (FormattedCharSequence line : statusLines) {
            if (y + LINE_H > footerY - 3) break;
            g.text(font, line, left, y, sent ? SUCCESS : TEXT_DIM, false);
            y += LINE_H;
        }
        y = footerY;
        for (FormattedCharSequence line : footnoteLines) {
            g.text(font, line, left, y, TEXT_DIM, false);
            y += LINE_H;
        }
        super.extractRenderState(g, mouseX, mouseY, partial);
    }

    @Override public void onClose() { MinecraftCompat.setScreen(minecraft, parent); }
    @Override public void removed() {
        pickerRequests.deactivate();
        captureRequests.deactivate();
        imagePreviews.values().forEach(FeedbackImagePreview::close);
        imagePreviews.clear();
        super.removed();
    }
    private static Component emailFootnote() {
        return tr("email");
    }
    @Override public boolean isPauseScreen() { return false; }
}
