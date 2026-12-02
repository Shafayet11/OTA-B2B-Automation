package com.takeoff.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.takeoff.config.ConfigManager;

/**
 * "My Users" ({@code /staff}, reached via the sidebar) - named after the
 * backend route rather than the sidebar label, like the rest of this suite.
 * Lets an agent create sub-agent staff accounts (role, transaction limit,
 * login credentials), edit one, or reset its password. None of these move
 * money directly - Transaction Limit only caps what the staff member can
 * spend per booking against the main agent's balance, it doesn't move
 * anything itself - so this suite creates and edits real staff accounts
 * rather than stopping short of submitting.
 *
 * <p>The Role field renders as a native {@code <select>} (unlike the shadcn
 * comboboxes used elsewhere in this app), so it's driven with
 * {@link Locator#selectOption}.
 */
public class StaffPage extends BasePage {

    public enum Role {
        SEARCHING("Searching"), BOOKING("Booking"), TICKETING("Ticketing");

        private final String label;

        Role(String label) {
            this.label = label;
        }
    }

    private final Locator addUserButton;
    private final Locator nameInput;
    private final Locator emailInput;
    private final Locator mobileInput;
    private final Locator roleSelect;
    private final Locator passwordInput;
    private final Locator confirmPasswordInput;
    private final Locator transactionLimitInput;
    private final Locator createStaffButton;
    private final Locator updateStaffButton;
    private final Locator resetPasswordButton;
    private final Locator closeDialogButton;

    public StaffPage(Page page) {
        super(page);
        this.addUserButton = page.locator("button:has-text('Add User')");
        this.nameInput = page.locator("input[name='userName']");
        this.emailInput = page.locator("input[name='userEmail']");
        this.mobileInput = page.locator("input[name='userMobileNo']");
        this.roleSelect = page.locator("select");
        this.passwordInput = page.locator("input[name='password']");
        this.confirmPasswordInput = page.locator("input[name='confirmPassword']");
        this.transactionLimitInput = page.locator("input[name='balanceLimit']");
        this.createStaffButton = page.locator("button:has-text('Create Staff')");
        this.updateStaffButton = page.locator("button:has-text('Update Staff')");
        this.resetPasswordButton = page.locator("[role=dialog] button:has-text('Reset Password')");
        // Two elements match "Close": this explicit footer button, and the dialog's
        // header X-icon (its accessible name is also "Close", via a sr-only span) -
        // .first() picks the footer button, which reliably closes the dialog; the
        // icon did not when tried (confirmed by exploration).
        this.closeDialogButton = page.locator("[role=dialog] button:has-text('Close')").first();
    }

    /** Navigates here directly - present on every authenticated page via the "My Users" sidebar link. */
    public void open() {
        page.navigate(ConfigManager.b2bUrl() + "staff");
        page.waitForSelector("text=Manage sub-agent staff accounts", new Page.WaitForSelectorOptions().setTimeout(15000));
    }

    public void openAddUserForm() {
        addUserButton.click();
    }

    /** Opens the "Edit Staff" form for the row whose name matches exactly. */
    public void openEditFormFor(String name) {
        rowFor(name).locator("button:has-text('Edit'), a:has-text('Edit')").click();
    }

    /** Opens the "Reset Password" form for the row whose name matches exactly. */
    public void openResetFormFor(String name) {
        rowFor(name).locator("button:has-text('Reset'), a:has-text('Reset')").click();
    }

    private Locator rowFor(String name) {
        return page.locator("tr", new Page.LocatorOptions().setHasText(name)).first();
    }

    /** Fills every required field on the "Create Staff" form. Does not submit. */
    public void fillCreateForm(String name, String email, String mobile, Role role,
                                String password, double transactionLimit) {
        nameInput.fill(name);
        emailInput.fill(email);
        mobileInput.fill(mobile);
        roleSelect.selectOption(role.label);
        passwordInput.fill(password);
        confirmPasswordInput.fill(password);
        transactionLimitInput.fill(String.valueOf(transactionLimit));
    }

    public void submitCreate() {
        createStaffButton.click();
    }

    /** Updates the role and transaction limit on an already-open "Edit Staff" form. Does not submit. */
    public void fillEditForm(Role role, double transactionLimit) {
        roleSelect.selectOption(role.label);
        transactionLimitInput.fill(String.valueOf(transactionLimit));
    }

    public void submitEdit() {
        updateStaffButton.click();
    }

    /** Fills the new password on an already-open "Reset Password" form. Does not submit. */
    public void fillResetForm(String newPassword) {
        passwordInput.fill(newPassword);
        confirmPasswordInput.fill(newPassword);
    }

    public void submitReset() {
        resetPasswordButton.click();
    }

    /**
     * Create and Reset leave the dialog open afterward on a confirmation
     * panel showing the new one-time credentials, needing an explicit
     * "Close" click; Update shows the same success text but then closes
     * itself shortly after, with no Close needed. The dialog's "Close"
     * button is actually its generic header icon, present even on the
     * un-submitted form - clicking it right after the submit button races
     * the real submission and can close the dialog before it completes
     * (confirmed by exploration). Waiting for the success text first removes
     * that race; re-checking the dialog is still open right before clicking
     * Close covers Update's self-close happening in between (confirmed by
     * exploration - clicking into an already-detaching dialog throws).
     */
    public void closeConfirmationDialog() {
        if (page.locator("[role=dialog]").count() == 0) {
            return;
        }
        try {
            page.getByText("successfully", new Page.GetByTextOptions().setExact(false)).first()
                    .waitFor(new Locator.WaitForOptions().setTimeout(15000));
        } catch (PlaywrightException noSuccessText) {
            return;
        }
        try {
            closeDialogButton.click(new Locator.ClickOptions().setTimeout(3000));
        } catch (PlaywrightException alreadyClosing) {
            // Update can start self-closing between the check above and this click.
        }
    }

    public int rowCountFor(String name) {
        return page.locator("tr", new Page.LocatorOptions().setHasText(name)).count();
    }

    public String roleFor(String name) {
        return rowFor(name).innerText();
    }
}
