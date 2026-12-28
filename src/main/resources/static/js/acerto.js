/*
 * Acerto: behaviour shared by the pages, loaded with "defer" from this origin (the content security
 * policy allows no inline scripts). Pages opt in through data attributes, so no page needs a script
 * of its own. The server validates every form again: nothing here is a rule, only help.
 */

/** Account menu: a click outside or Escape closes it. */
function setUpAccountMenu(menu) {
    document.addEventListener("click", (event) => {
        if (!menu.contains(event.target)) {
            menu.open = false;
        }
    });
    menu.addEventListener("keydown", (event) => {
        if (event.key === "Escape" && menu.open) {
            menu.open = false;
            menu.querySelector("summary").focus();
        }
    });
}

/** data-exclusive: checking one box of the group clears the others; none may stay checked. */
function setUpExclusiveChoices(group) {
    group.addEventListener("change", ({target}) => {
        if (target.type !== "checkbox" || !target.checked) {
            return;
        }
        group.querySelectorAll('input[type="checkbox"]').forEach((box) => {
            if (box !== target) {
                box.checked = false;
            }
        });
    });
}

/**
 * data-shown-when="field=value": the part of the form that only matters for one answer. Hidden
 * fields are disabled too, so they are neither validated by the browser nor sent.
 */
function setUpConditionalPart(part) {
    const [field, value] = part.dataset.shownWhen.split("=");
    const form = part.closest("form");
    const update = () => {
        const shown = new FormData(form).get(field) === value;
        part.hidden = !shown;
        part.querySelectorAll("input, select, textarea").forEach((input) => {
            input.disabled = !shown;
        });
    };
    form.addEventListener("change", update);
    update();
}

/** data-order-item: shows only the options and the accompaniments of the chosen dish. */
function setUpOrderItem(item) {
    const dish = item.querySelector("select");
    const update = () => {
        const allowed = (dish.selectedOptions[0]?.dataset.options ?? "").split(" ");
        const offering = dish.value.split(":")[0];
        item.querySelectorAll("[data-offering]").forEach((group) => {
            group.hidden = group.dataset.offering !== offering;
            group.querySelectorAll("input").forEach((input) => { input.disabled = group.hidden; });
        });
        item.querySelectorAll('[data-exclusive] input[type="checkbox"]').forEach((box) => {
            const available = allowed.includes(box.value);
            box.closest("label").hidden = !available;
            if (!available) {
                box.checked = false;
            }
        });
    };
    dish.addEventListener("change", update);
    update();
}

/**
 * data-opens-dialog="id": opens a dialog for the day of the button (data-date, shown as data-label).
 * Errors left by a previous try belong to another day, so they go away.
 */
function setUpDialogOpener(button) {
    const dialog = document.getElementById(button.dataset.opensDialog);
    button.addEventListener("click", () => {
        dialog.querySelectorAll('[role="alert"]').forEach((error) => error.remove());
        dialog.querySelector('input[name="date"]').value = button.dataset.date;
        dialog.querySelector("[data-dialog-label]").textContent = button.dataset.label;
        dialog.showModal();
    });
}

/** Closes from its cancel button (Escape is native); data-open: the server sent it back with errors. */
function setUpDialog(dialog) {
    dialog.querySelector("[data-closes-dialog]").addEventListener("click", () => dialog.close());
    if (dialog.dataset.open) {
        dialog.showModal();
    }
}

/**
 * data-copies="id": copies that field and says so on the button for a moment. The clipboard API
 * needs HTTPS (or localhost); without it, the older command copies the selected text.
 */
function setUpCopyButton(button) {
    const field = document.getElementById(button.dataset.copies);
    const label = button.textContent;
    let timer;
    button.setAttribute("aria-live", "polite");
    button.addEventListener("click", async () => {
        let copied;
        try {
            await navigator.clipboard.writeText(field.value);
            copied = true;
        } catch {
            field.focus();
            field.select();
            copied = document.execCommand("copy");
        }
        if (copied) {
            button.textContent = button.dataset.copiedLabel;
            clearTimeout(timer);
            timer = setTimeout(() => { button.textContent = label; }, 2500);
        }
    });
}

/**
 * data-reloads-when-changed="url": asks that address for a status every few seconds and reloads the
 * page once it differs from data-status. Rests while the page is hidden, such as when the customer
 * is in the bank's app, and asks at once when they come back.
 */
function setUpStatusWatch(watched) {
    const check = async () => {
        if (document.hidden) {
            return;
        }
        try {
            const response = await fetch(watched.dataset.reloadsWhenChanged, {cache: "no-store"});
            // Redirected: the session ended, and reloading leads to the login.
            if (response.redirected || (response.ok && await response.text() !== watched.dataset.status)) {
                location.reload();
            }
        } catch {
            // Offline for a moment: the next try answers.
        }
    };
    setInterval(check, 4000);
    document.addEventListener("visibilitychange", check);
}

/** data-adds-row="template id" data-to="list id": appends a copy of the template with the next index. */
function setUpRowAdder(button) {
    const template = document.getElementById(button.dataset.addsRow);
    const list = document.getElementById(button.dataset.to);
    let index = list.querySelectorAll(".row").length;
    button.addEventListener("click", () => {
        const row = template.content.firstElementChild.cloneNode(true);
        row.querySelectorAll("[name]").forEach((input) => {
            input.name = input.name.replace("{index}", index);
        });
        index += 1;
        list.append(row);
        row.querySelector("input").focus();
    });
}

// "pageshow" runs after the browser restores what was typed, also when going back to a page.
window.addEventListener("pageshow", (event) => {
    if (event.persisted) {
        return; // The page comes back as it was, with its listeners.
    }
    document.querySelectorAll("details.account").forEach(setUpAccountMenu);
    document.querySelectorAll("[data-exclusive]").forEach(setUpExclusiveChoices);
    document.querySelectorAll("[data-shown-when]").forEach(setUpConditionalPart);
    document.querySelectorAll("[data-order-item]").forEach(setUpOrderItem);
    document.querySelectorAll("[data-opens-dialog]").forEach(setUpDialogOpener);
    document.querySelectorAll("dialog").forEach(setUpDialog);
    document.querySelectorAll("[data-adds-row]").forEach(setUpRowAdder);
    document.querySelectorAll("[data-copies]").forEach(setUpCopyButton);
    document.querySelectorAll("[data-reloads-when-changed]").forEach(setUpStatusWatch);
});
