(() => {
    async function fetchInventoryBatches() {
        const response = await fetch("/api/inventory");
        if (!response.ok) {
            throw new Error("Could not load active inventory.");
        }
        return response.json();
    }

    function sortByExpiration(batches) {
        return [...batches].sort((first, second) =>
            first.expirationDate.localeCompare(second.expirationDate) || first.id.localeCompare(second.id)
        );
    }

    function initializeDispatch(form) {
        if (!form) {
            return;
        }
        const productSelect = form.elements.productName;
        const batchSelect = form.elements.batchId;
        const quantityInput = form.elements.quantity;
        const overrideField = document.querySelector("#override-field");
        const overrideInput = form.elements.overrideReason;
        const dispatchHint = document.querySelector("#dispatch-hint");
        let batches = [];

        function eligibleBatches(productName) {
            return sortByExpiration(batches.filter(batch =>
                batch.productName === productName && batch.quantity > 0 && batch.dispatchable
            ));
        }

        function updateSelectedBatch() {
            const productBatches = batches.filter(batch =>
                batch.productName === productSelect.value && batch.quantity > 0
            );
            const selected = productBatches.find(batch => batch.id === batchSelect.value);
            const eligible = eligibleBatches(productSelect.value);
            const earliest = eligible[0];

            quantityInput.disabled = !selected || !selected.dispatchable;
            quantityInput.max = selected ? selected.quantity : "";
            quantityInput.value = selected && selected.dispatchable ? "1" : "";
            overrideField.hidden = !selected || !earliest || selected.id === earliest.id;
            overrideInput.required = !overrideField.hidden;
            overrideInput.value = "";

            if (!selected) {
                dispatchHint.textContent = "";
            } else if (!selected.dispatchable) {
                dispatchHint.textContent = "Expired use-by batches cannot be dispatched.";
            } else {
                dispatchHint.textContent = `${selected.quantity} units available. Earliest eligible batch: ${
                    earliest ? `${earliest.expirationDate} (${earliest.id.slice(0, 8)})` : "none"
                }.`;
            }
        }

        function updateBatchOptions() {
            const currentId = batchSelect.value;
            const options = sortByExpiration(batches.filter(batch =>
                batch.productName === productSelect.value && batch.quantity > 0
            ));

            batchSelect.innerHTML = '<option value="">Select a batch</option>' + options.map(batch => `
                <option value="${escapeHtml(batch.id)}" ${!batch.dispatchable ? "disabled" : ""}>
                    ${escapeHtml(formatDate(batch.expirationDate))} — ${batch.quantity} units — ${escapeHtml(batch.storageLocation)}
                    ${batch.dispatchable ? "" : "(expired use-by)"}
                </option>`).join("");
            batchSelect.disabled = options.length === 0;

            if (options.some(batch => batch.id === currentId && batch.dispatchable)) {
                batchSelect.value = currentId;
            } else {
                const firstEligible = options.find(batch => batch.dispatchable);
                batchSelect.value = firstEligible ? firstEligible.id : "";
            }
            updateSelectedBatch();
        }

        async function loadBatches() {
            try {
                batches = await fetchInventoryBatches();
                const products = [...new Set(batches.filter(batch => batch.quantity > 0).map(batch => batch.productName))]
                    .sort((first, second) => first.localeCompare(second));
                productSelect.innerHTML = '<option value="">Select a product</option>' + products.map(product =>
                    `<option value="${escapeHtml(product)}">${escapeHtml(product)}</option>`
                ).join("");
                productSelect.disabled = products.length === 0;
                if (products.length > 0) {
                    productSelect.value = products[0];
                    updateBatchOptions();
                } else {
                    dispatchHint.textContent = "There is no active stock available to dispatch.";
                }
            } catch (error) {
                showNotice(error.message, true);
            }
        }

        productSelect.addEventListener("change", updateBatchOptions);
        batchSelect.addEventListener("change", updateSelectedBatch);
        form.addEventListener("submit", async event => {
            event.preventDefault();
            hideNotice();
            if (!form.reportValidity()) {
                return;
            }
            const selected = batches.find(batch => batch.id === batchSelect.value);
            const request = {
                quantity: Number(quantityInput.value),
                overrideReason: overrideField.hidden ? null : overrideInput.value.trim()
            };
            try {
                const response = await fetchWithCsrf(`/api/inventory/${selected.id}/dispatch`, {
                    method: "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify(request)
                });
                const result = await response.json();
                if (!response.ok) {
                    throw new Error(result.message || "Could not dispatch stock.");
                }
                showNotice(`Dispatched ${request.quantity} units of ${result.productName}.`);
                await loadBatches();
            } catch (error) {
                showNotice(error.message, true);
            }
        });

        loadBatches();
    }

    function initializeDiscard(form) {
        if (!form) {
            return;
        }
        const batchSelect = form.elements.batchId;
        const quantityInput = form.elements.quantity;
        const discardHint = document.querySelector("#discard-hint");
        let batches = [];

        function updateSelectedBatch() {
            const batch = batches.find(item => item.id === batchSelect.value);
            quantityInput.disabled = !batch;
            quantityInput.max = batch ? batch.quantity : "";
            quantityInput.value = batch ? "1" : "";
            discardHint.textContent = batch ? `${batch.quantity} units available.` : "";
        }

        async function loadBatches() {
            try {
                batches = await fetchInventoryBatches();
                const availableBatches = sortByExpiration(batches.filter(batch => batch.quantity > 0));
                batchSelect.innerHTML = '<option value="">Select a batch</option>' + availableBatches
                    .map(batch => `
                        <option value="${escapeHtml(batch.id)}">
                            ${escapeHtml(batch.productName)} — ${escapeHtml(formatDate(batch.expirationDate))}
                            — ${batch.quantity} units — ${escapeHtml(batch.storageLocation)}
                        </option>`).join("");
                batchSelect.disabled = availableBatches.length === 0;
                if (availableBatches.length > 0) {
                    batchSelect.selectedIndex = 1;
                    updateSelectedBatch();
                } else {
                    discardHint.textContent = "There is no active stock to discard.";
                }
            } catch (error) {
                showNotice(error.message, true);
            }
        }

        batchSelect.addEventListener("change", updateSelectedBatch);
        form.addEventListener("submit", async event => {
            event.preventDefault();
            hideNotice();
            if (!form.reportValidity()) {
                return;
            }
            const request = {
                batchId: batchSelect.value,
                quantity: Number(quantityInput.value),
                reason: form.elements.reason.value
            };
            try {
                const response = await fetchWithCsrf("/api/admin/discards", {
                    method: "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify(request)
                });
                const result = await response.json();
                if (!response.ok) {
                    throw new Error(result.message || "Could not discard stock.");
                }
                showNotice(`Discarded ${request.quantity} units of ${result.productName}.`);
                form.elements.reason.value = "";
                await loadBatches();
            } catch (error) {
                showNotice(error.message, true);
            }
        });

        loadBatches();
    }

    function initializeMovementHistory(rows) {
        if (!rows) {
            return;
        }
        const emptyState = document.querySelector("#movements-empty");

        function formatTimestamp(value) {
            if (!value) {
                return "—";
            }
            const normalized = value.includes("T") ? value : `${value.replace(" ", "T")}Z`;
            return new Intl.DateTimeFormat("en-US", {
                dateStyle: "medium",
                timeStyle: "short"
            }).format(new Date(normalized));
        }

        async function loadMovements() {
            try {
                const response = await fetch("/api/movements");
                if (!response.ok) {
                    throw new Error("Could not load movement history.");
                }
                const movements = await response.json();
                rows.innerHTML = movements.map(movement => `
                    <tr>
                        <td>${escapeHtml(formatTimestamp(movement.createdAt))}</td>
                        <td>${escapeHtml(movement.productName)}</td>
                        <td>${escapeHtml(movement.batchId)}</td>
                        <td>${escapeHtml(movement.type)}</td>
                        <td>${movement.quantity}</td>
                        <td>${escapeHtml(movement.fullName)} (${escapeHtml(movement.username)})</td>
                        <td>${escapeHtml(movement.reason || "—")}</td>
                    </tr>`).join("");
                emptyState.hidden = movements.length > 0;
            } catch (error) {
                showNotice(error.message, true);
            }
        }

        loadMovements();
    }

    initializeDispatch(document.querySelector("#dispatch-form"));
    initializeDiscard(document.querySelector("#discard-form"));
    initializeMovementHistory(document.querySelector("#movement-rows"));
})();
