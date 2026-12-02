package com.takeoff.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;

/**
 * The homepage ("/") also hosts the B2B login card (see LoginPage) and, on
 * some loads, a promotional dialog that overlays the whole page and blocks
 * every click until dismissed.
 */
public class HomePage extends BasePage {

    private final Locator closeDialogButton;

    public HomePage(Page page) {
        super(page);
        this.closeDialogButton = page.locator("button:has-text('Close')");
    }

    /**
     * No-op if the promo dialog isn't showing. The dialog can mount a moment
     * after the page itself finishes loading rather than being there
     * immediately (confirmed by exploration: a single 3s attempt called
     * right after navigation can miss it entirely, only for it to appear a
     * beat later and then sit there blocking every subsequent click) - retry
     * a few times instead of giving up after the first miss.
     */
    public void dismissPromoDialogIfPresent() {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                closeDialogButton.first().click(new Locator.ClickOptions().setTimeout(3000));
                return;
            } catch (PlaywrightException ignored) {
            }
        }
    }
}
