package com.takeoff.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.AriaRole;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.regex.Pattern;

public abstract class BasePage {

    protected final Page page;

    protected BasePage(Page page) {
        this.page = page;
    }

    public String currentUrl() {
        return page.url();
    }

    public String title() {
        return page.title();
    }

    /**
     * Shared shadcn/radix form pattern across this app's pages: a labeled
     * field renders as a control (input/button) plus a label, both inside a
     * "relative" wrapper div - the label sits after the control on some
     * forms (a floating {@code <span>}) and before it on others (a plain
     * {@code <label>}). The label isn't necessarily a *direct* child of that
     * wrapper (confirmed by exploration - some forms nest it one level
     * deeper, inside the same flex container as the control), so this
     * matches it as a descendant rather than requiring {@code >}. Scoping to
     * the wrapper is how an individual field gets identified, since most
     * controls share generic placeholders or no name attribute at all.
     */
    protected Locator fieldByLabel(String label) {
        return page.locator(
                "div.relative:has(span:has-text('" + label + "')), " +
                        "div.relative:has(label:has-text('" + label + "'))");
    }

    /** Opens a shadcn/radix Select trigger (role=combobox) and picks the option with this exact text. */
    protected void selectDropdown(String label, String optionText) {
        fieldByLabel(label).locator("button[role=combobox]").click();
        page.getByRole(AriaRole.OPTION, new Page.GetByRoleOptions().setName(optionText).setExact(true)).click();
    }

    /**
     * Opens a date-picker popover and picks a day. If the target date is
     * already in the calendar's default view (e.g. today, for a "deposit
     * date" field), clicks it directly - some forms tie a short-lived value
     * to the moment the popover opens (the Bkash/Nagad Payment Request forms
     * reject submission with "gateway service charge amount has been
     * modified" once too much time has passed navigating the calendar), so
     * skipping unnecessary navigation matters there. Otherwise falls back to
     * the Year/Month select dropdowns (not prev/next paging, which would be
     * impractical for a decades-old date) - Year first, since the Month
     * dropdown's enabled/disabled options are computed against whichever
     * year is currently showing.
     */
    protected void pickDate(Locator trigger, LocalDate date) {
        trigger.click();
        Locator dialog = page.locator("[role=dialog]").last();
        Locator dayButton = dialog.locator("button[data-day='" + date.getMonthValue() + "/" + date.getDayOfMonth() + "/" + date.getYear() + "']");
        try {
            dayButton.click(new Locator.ClickOptions().setTimeout(1500));
            return;
        } catch (PlaywrightException notInDefaultView) {
            // Falls through to explicit Year/Month navigation below.
        }
        dialog.locator("button[aria-label='Choose the Year']").click();
        clickCalendarOption(String.valueOf(date.getYear()));
        dialog.locator("button[aria-label='Choose the Month']").click();
        clickCalendarOption(date.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH));
        dayButton.click();
    }

    /**
     * Clicks a Year/Month popover option. These can report "element is not
     * stable" indefinitely on this app (observed: 30s of continuous retries,
     * never resolving) - likely a nearby live-updating element (e.g. a fare
     * hold countdown) causing a layout reflow on every render tick, which
     * defeats Playwright's two-consecutive-frames stability check even
     * though the option itself isn't actually moving.
     */
    private void clickCalendarOption(String optionText) {
        clickResilient(page.getByRole(AriaRole.OPTION, new Page.GetByRoleOptions().setName(optionText).setExact(true)));
    }

    /**
     * Fails fast on the normal click, then falls back to a force click (skips
     * the stability/hit-testing checks, not the visibility one) - the
     * locator is re-resolved against the live DOM either way, so the force
     * click still lands on whatever instance of the element exists at that
     * moment rather than a stale handle. Some lists on this app (e.g. the
     * airport autocomplete) keep remounting their rows as search results
     * stream in, which otherwise defeats Playwright's stability check
     * indefinitely (observed: 30s of continuous "element was detached from
     * the DOM, retrying" without ever settling).
     */
    protected void clickResilient(Locator target) {
        try {
            target.click(new Locator.ClickOptions().setTimeout(5000));
        } catch (PlaywrightException unstable) {
            target.click(new Locator.ClickOptions().setForce(true).setTimeout(5000));
        }
    }

    /**
     * Logs out via the account-menu "Logout" link in the topbar, present on
     * every authenticated page regardless of which account (main agent or a
     * sub-agent staff login) is signed in - the topbar always shows the
     * agency's own name, never the individual staff member's, so the trigger
     * is matched by the "(FTxxxxx)" agent-code pattern next to it rather than
     * a specific name.
     */
    public void logout() {
        page.locator("button", new Page.LocatorOptions().setHasText(Pattern.compile("\\(FT\\d+\\)"))).first().click();
        page.getByText("Logout", new Page.GetByTextOptions().setExact(true)).click();
        page.waitForTimeout(2000);
        new HomePage(page).dismissPromoDialogIfPresent();
    }
}
