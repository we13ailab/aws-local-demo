(() => {
    'use strict';

    const $ = (selector, root = document) => root.querySelector(selector);
    const $$ = (selector, root = document) => Array.from(root.querySelectorAll(selector));

    const viewMeta = {
        overview: ['Overview', 'Live resources, order workflow, and behind-the-scenes activity.'],
        journey: ['Order Journey', 'One click drives a single order through every local AWS service.'],
        sqs: ['Amazon SQS', 'Inspect queues, send probes, exercise retries, and redrive the DLQ.'],
        sns: ['Amazon SNS', 'Publish test events and inspect topic subscriptions and fanout.'],
        dynamodb: ['Amazon DynamoDB', 'Write and query the derived order timeline table.'],
        s3: ['Amazon S3', 'Inspect invoice objects, upload probes, and generate presigned URLs.'],
        ses: ['Amazon SES', 'Send test email and inspect messages captured by the local emulator.'],
        platform: ['Security & Platform', 'Inspect MySQL, Redis, RDS, Secrets Manager, SSM, KMS, IAM, and STS resources.'],
        phase6: ['Events & Identity', 'Inspect EventBridge expiry, issue Cognito access tokens, and write CloudWatch Logs probes.'],
        deployment: ['ECR · EKS · Helm', 'Inspect the image repository, cluster, and live API/worker rollout process.']
    };

    const state = {
        currentView: 'overview',
        overview: null,
        activity: [],
        activitySignature: '',
        sqs: null,
        sns: null,
        dynamodb: null,
        s3: null,
        ses: null,
        platform: null,
        phase6: null,
        deployment: null,
        journey: null,
        busy: new Set()
    };

    function escapeHtml(value) {
        if (value === null || value === undefined) return '';
        return String(value)
            .replaceAll('&', '&amp;')
            .replaceAll('<', '&lt;')
            .replaceAll('>', '&gt;')
            .replaceAll('"', '&quot;')
            .replaceAll("'", '&#39;');
    }

    function pretty(value) {
        if (value === undefined) return '';
        try {
            return JSON.stringify(value, null, 2);
        } catch {
            return String(value);
        }
    }

    function fmtTime(value) {
        if (!value) return '—';
        const date = new Date(value);
        if (Number.isNaN(date.getTime())) return String(value);
        return date.toLocaleTimeString([], { hour12: false });
    }

    function fmtDateTime(value) {
        if (!value) return '—';
        const date = new Date(value);
        if (Number.isNaN(date.getTime())) return String(value);
        return date.toLocaleString([], { hour12: false });
    }

    function money(cents) {
        const number = Number(cents);
        if (!Number.isFinite(number)) return '—';
        return '$' + (number / 100).toFixed(2);
    }

    function statusClass(status) {
        const value = String(status || '').toLowerCase();
        if (['ok', 'confirmed', 'created', 'active', 'published', 'true'].includes(value)) return 'ok';
        if (['error', 'failed', 'cancelled', 'false'].includes(value)) return 'error';
        if (['info', 'placed', 'probe', 'updating', 'pending', 'fallback'].includes(value)) return 'info';
        if (['warn', 'warning'].includes(value)) return 'warn';
        return 'neutral';
    }

    async function api(path, options = {}) {
        const init = {
            method: options.method || 'GET',
            headers: { Accept: 'application/json' }
        };
        if (options.body !== undefined) {
            init.headers['Content-Type'] = 'application/json';
            init.body = typeof options.body === 'string' ? options.body : JSON.stringify(options.body);
        }
        let response;
        try {
            response = await fetch(path, init);
        } catch (networkError) {
            throw new Error('Network error: ' + networkError.message);
        }
        const contentType = response.headers.get('content-type') || '';
        let payload = null;
        if (response.status !== 204) {
            const text = await response.text();
            if (text) {
                if (contentType.includes('json')) {
                    try { payload = JSON.parse(text); } catch { payload = text; }
                } else {
                    payload = text;
                }
            }
        }
        if (!response.ok) {
            const detail = payload && typeof payload === 'object'
                ? (payload.detail || payload.message || payload.title)
                : payload;
            const error = new Error(detail || ('HTTP ' + response.status));
            error.status = response.status;
            error.payload = payload;
            throw error;
        }
        return payload;
    }

    function toast(message, tone = 'ok') {
        const stack = $('#toast-stack');
        const node = document.createElement('div');
        node.className = 'toast ' + tone;
        node.textContent = message;
        stack.appendChild(node);
        setTimeout(() => node.remove(), 4200);
    }

    function sleep(ms) {
        return new Promise(resolve => setTimeout(resolve, ms));
    }

    function setBusy(button, busy) {
        if (!button) return;
        button.disabled = busy;
    }

    function initializeTheme() {
        const root = document.documentElement;
        const toggle = $('#theme-toggle');
        const icon = $('#theme-icon');
        const label = $('#theme-label');
        const year = $('#current-year');
        const systemPreference = window.matchMedia('(prefers-color-scheme: light)');
        let hasSavedPreference = false;

        try {
            const savedTheme = localStorage.getItem('flashsale-dashboard-theme');
            hasSavedPreference = savedTheme === 'light' || savedTheme === 'dark';
        } catch {
            hasSavedPreference = false;
        }

        const applyTheme = theme => {
            const nextTheme = theme === 'light' ? 'light' : 'dark';
            const nextAction = nextTheme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme';
            root.dataset.theme = nextTheme;
            root.style.colorScheme = nextTheme;
            toggle.setAttribute('aria-label', nextAction);
            toggle.title = nextAction;
            icon.textContent = nextTheme === 'dark' ? '☀' : '☾';
            label.textContent = nextTheme === 'dark' ? 'Light theme' : 'Dark theme';
        };

        applyTheme(root.dataset.theme || (systemPreference.matches ? 'light' : 'dark'));
        year.textContent = String(new Date().getFullYear());

        toggle.addEventListener('click', () => {
            const nextTheme = root.dataset.theme === 'dark' ? 'light' : 'dark';
            hasSavedPreference = true;
            applyTheme(nextTheme);
            try {
                localStorage.setItem('flashsale-dashboard-theme', nextTheme);
            } catch {
                // The theme still applies for this page view when storage is unavailable.
            }
        });

        systemPreference.addEventListener('change', event => {
            if (!hasSavedPreference) applyTheme(event.matches ? 'light' : 'dark');
        });
    }

    async function withButton(button, action) {
        if (button && button.dataset.busy === '1') return;
        if (button) {
            button.dataset.busy = '1';
            button.disabled = true;
            const original = button.textContent;
            button.dataset.label = original;
            button.textContent = 'Working…';
        }
        try {
            await action();
        } catch (error) {
            toast(error.message || 'Action failed', 'error');
            console.error(error);
        } finally {
            if (button) {
                button.disabled = false;
                button.dataset.busy = '';
                if (button.dataset.label) {
                    button.textContent = button.dataset.label;
                    delete button.dataset.label;
                }
            }
        }
    }

    /* --------------------------------------------------------------------- */
    /* Navigation                                                            */
    /* --------------------------------------------------------------------- */

    function switchView(view) {
        if (!viewMeta[view]) view = 'overview';
        state.currentView = view;
        $$('.nav-item').forEach(item => item.classList.toggle('active', item.dataset.view === view));
        $$('.view').forEach(section => section.classList.toggle('active', section.id === 'view-' + view));
        $('#view-title').textContent = viewMeta[view][0];
        $('#view-subtitle').textContent = viewMeta[view][1];
        if (view === 'overview') loadOverview();
        if (view === 'sqs') loadSqs();
        if (view === 'sns') loadSns();
        if (view === 'dynamodb') loadDynamodb();
        if (view === 's3') loadS3();
        if (view === 'ses') loadSes();
        if (view === 'platform') loadPlatform();
        if (view === 'phase6') loadPhase6();
        if (view === 'deployment') loadDeployment();
    }

    function serviceView(serviceId) {
        if (['api'].includes(serviceId)) return 'overview';
        if (['mysql', 'redis', 'rds', 'secretsmanager', 'ssm', 'kms', 'iam'].includes(serviceId)) return 'platform';
        if (['eventbridge', 'cognito', 'cloudwatch'].includes(serviceId)) return 'phase6';
        if (['ecr', 'eks', 'helm'].includes(serviceId)) return 'deployment';
        return serviceId;
    }

    /* --------------------------------------------------------------------- */
    /* Overview                                                              */
    /* --------------------------------------------------------------------- */

    async function loadOverview() {
        try {
            const overview = await api('/dev/dashboard/overview');
            state.overview = overview;
            renderOverview();
        } catch (error) {
            $('#services-summary').textContent = 'Overview unavailable: ' + error.message;
            console.error(error);
        }
    }

    function renderOverview() {
        const overview = state.overview;
        if (!overview) return;
        const counts = overview.counts || {};

        $('#side-env').textContent = (overview.activeProfiles || ['default']).join(', ') + ' profile';
        $('#side-endpoint').textContent = overview.awsEndpoint
            ? overview.region + ' · ' + overview.awsEndpoint
            : overview.region + ' · AWS default chain';
        $('#side-status-dot').className = 'dot ' + (overview.messagingEnabled ? 'ok' : 'warn');

        const flociUrl = overview.links && overview.links.flociConsole
            ? overview.links.flociConsole : 'http://localhost:4566/_floci/ui';
        $('#floci-link').href = flociUrl;
        $('#quick-floci-link').href = flociUrl;
        if (overview.links) {
            $('#swagger-link').href = overview.links.swaggerUi || '/swagger-ui.html';
            $('#openapi-link').href = overview.links.openApi || '/v3/api-docs';
            $('#health-link').href = overview.links.health || '/actuator/health';
        }

        $('#overview-stats').innerHTML = [
            stat('Orders', counts.orders ?? 0, 'MySQL source of truth'),
            stat('Pending outbox', counts.outboxPending ?? 0, (counts.outboxPublished ?? 0) + ' already published', 'blue'),
            stat('Worker receipts', counts.workerReceipts ?? 0, (counts.probeReceipts ?? 0) + ' probe receipts', 'green'),
            stat('Timeline events', counts.timelineReceipts ?? 0, 'Projected into DynamoDB', 'purple'),
            stat('Invoices', counts.invoices ?? 0, (counts.emailReceipts ?? 0) + ' emails sent')
        ].join('');

        $('#services-summary').textContent = 'Region ' + overview.region
            + ' · account ' + overview.accountId
            + (overview.messagingEnabled ? ' · messaging ON' : ' · messaging OFF');

        const serviceCards = (overview.services || []).map(service => `
            <article class="service-card" data-service="${escapeHtml(service.id)}">
                <div class="service-top">
                    <span class="service-icon">${escapeHtml(service.name.replace('Amazon ', ''))}</span>
                    <span class="badge">${escapeHtml(service.phase)}</span>
                </div>
                <h3>${escapeHtml(service.name)}</h3>
                <p>${escapeHtml(service.description)}</p>
                <div class="service-resource">${escapeHtml(service.resource)}</div>
                <button class="btn small" data-action="open-service" data-service-view="${escapeHtml(serviceView(service.id))}">Inspect &amp; test →</button>
            </article>
        `).join('');
        $('#service-cards').innerHTML = serviceCards || '<div class="empty-state">No services configured.</div>';

        const orders = overview.recentOrders || [];
        $('#recent-orders').innerHTML = orders.length === 0
            ? '<div class="empty-state">No orders yet. Run the order journey to create one.</div>'
            : `<table class="data">
                <thead><tr><th>Order</th><th>Customer</th><th>Qty</th><th>Total</th><th>Status</th><th>Created</th><th></th></tr></thead>
                <tbody>${orders.map(order => `
                    <tr>
                        <td class="mono">${escapeHtml(order.id)}</td>
                        <td>${escapeHtml(order.customerId)}</td>
                        <td>${escapeHtml(order.quantity)}</td>
                        <td>${escapeHtml(money(Number(order.unitPriceCents) * Number(order.quantity)))}</td>
                        <td><span class="status-chip ${statusClass(order.status)}">${escapeHtml(order.status)}</span></td>
                        <td>${escapeHtml(fmtTime(order.createdAt))}</td>
                        <td>
                            <button class="btn small ghost" data-action="order-timeline" data-order-id="${escapeHtml(order.id)}">Timeline</button>
                            <button class="btn small ghost" data-action="order-invoice" data-order-id="${escapeHtml(order.id)}">Invoice</button>
                        </td>
                    </tr>`).join('')}
                </tbody></table>`;
    }

    function stat(label, value, hint, tone = '') {
        return `<div class="stat ${tone}">
            <div class="stat-label">${escapeHtml(label)}</div>
            <div class="stat-value">${escapeHtml(value)}</div>
            <div class="stat-hint">${escapeHtml(hint || '')}</div>
        </div>`;
    }

    async function redisProbe(button) {
        const result = $('#platform-redis-result') || $('#quick-result');
        await withButton(button, async () => {
            try {
                const response = await api('/dev/probes/redis', { method: 'POST' });
                result.className = 'result-box ok';
                result.innerHTML = `<strong>Redis probe OK</strong> · TTL ${escapeHtml(response.ttlSeconds)}s
                    <pre>${escapeHtml(pretty(response))}</pre>`;
                const quick = $('#quick-result');
                if (quick && result !== quick) {
                    quick.className = 'result-box ok';
                    quick.innerHTML = `<strong>Redis probe OK</strong> · TTL ${escapeHtml(response.ttlSeconds)}s`;
                }
                loadActivity();
            } catch (error) {
                result.className = 'result-box error';
                result.innerHTML = `<strong>Redis probe failed</strong> · ${escapeHtml(error.message)}`;
                const quick = $('#quick-result');
                if (quick && result !== quick) {
                    quick.className = 'result-box error';
                    quick.textContent = 'Redis probe failed: ' + error.message;
                }
            }
        });
    }

    async function orderTimeline(orderId) {
        const input = $('#dynamo-query-order');
        input.value = orderId;
        switchView('dynamodb');
        await runDynamoTimelineQuery(orderId);
    }

    async function orderInvoice(orderId) {
        const input = $('#s3-invoice-order');
        input.value = orderId;
        switchView('s3');
        await createInvoice(orderId, $('#s3-invoice-result'));
    }

    /* --------------------------------------------------------------------- */
    /* Activity feed                                                         */
    /* --------------------------------------------------------------------- */

    async function loadActivity() {
        try {
            const entries = await api('/dev/dashboard/activity?limit=80');
            const signature = JSON.stringify(entries.map(entry => entry.id));
            if (signature === state.activitySignature) return;
            state.activitySignature = signature;
            state.activity = entries;
            renderActivity();
        } catch (error) {
            console.error(error);
        }
    }

    function renderActivity() {
        const feed = $('#activity-feed');
        if (!state.activity.length) {
            feed.innerHTML = '<div class="empty-activity">Waiting for activity…<br><small>Run a probe or the order journey.</small></div>';
            return;
        }
        feed.innerHTML = state.activity.map(entry => {
            const tone = entry.status === 'fallback' ? 'fallback' : entry.status;
            return `<div class="activity-item ${escapeHtml(tone)}" data-activity-id="${escapeHtml(entry.id)}">
                <div class="activity-top">
                    <strong><span class="svc-tag" data-svc="${escapeHtml(entry.service)}">${escapeHtml(entry.service)}</span>${escapeHtml(entry.action)}</strong>
                    <time>${escapeHtml(fmtTime(entry.timestamp))}</time>
                </div>
                <div class="activity-message">${escapeHtml(entry.message)}</div>
                <div class="activity-details"><pre>${escapeHtml(pretty(entry.details || {}))}</pre></div>
            </div>`;
        }).join('');
    }

    async function clearActivity(button) {
        await withButton(button, async () => {
            await api('/dev/dashboard/activity', { method: 'DELETE' });
            state.activity = [];
            state.activitySignature = '';
            renderActivity();
            toast('Activity feed cleared');
        });
    }

    /* --------------------------------------------------------------------- */
    /* SQS                                                                   */
    /* --------------------------------------------------------------------- */

    async function loadSqs() {
        try {
            const overview = await api('/dev/dashboard/sqs');
            state.sqs = overview;
            renderSqs();
        } catch (error) {
            $('#sqs-queues').innerHTML = `<div class="empty-state">SQS unavailable: ${escapeHtml(error.message)}</div>`;
        }
    }

    function renderSqs() {
        const queues = (state.sqs && state.sqs.queues) || [];
        $('#sqs-queues').innerHTML = queues.map(queue => {
            const isDlq = /dlq/i.test(queue.name) || /dead/i.test(queue.role || '');
            return `<div class="queue-card">
                <div class="queue-top">
                    <strong>${escapeHtml(queue.name)}</strong>
                    <span class="status-chip ${isDlq ? 'warn' : 'info'}">${escapeHtml(isDlq ? 'DLQ' : 'Queue')}</span>
                </div>
                <div class="small muted">${escapeHtml(queue.role)}</div>
                <div class="queue-stats">
                    <div><b>${escapeHtml(queue.visibleMessages)}</b>visible</div>
                    <div><b>${escapeHtml(queue.inFlightMessages)}</b>in flight</div>
                    <div><b>${escapeHtml(queue.delayedMessages)}</b>delayed</div>
                    <div><b>${escapeHtml(queue.visibilityTimeoutSeconds)}s</b>timeout</div>
                </div>
                <div class="queue-meta">
                    <span class="mono">${escapeHtml(queue.url)}</span>
                    ${queue.deadLetterTarget ? `<span>Redrive target: <code>${escapeHtml(queue.deadLetterTarget)}</code> · max receives <code>${escapeHtml(queue.maxReceiveCount)}</code></span>` : ''}
                    ${queue.redrivePolicy ? `<details class="raw-details"><summary>Redrive policy JSON</summary><pre>${escapeHtml(pretty(safeJson(queue.redrivePolicy)))}</pre></details>` : ''}
                    ${queue.policy ? `<details class="raw-details"><summary>Access policy JSON</summary><pre>${escapeHtml(pretty(safeJson(queue.policy)))}</pre></details>` : ''}
                </div>
            </div>`;
        }).join('') || '<div class="empty-state">No queues reported by the emulator.</div>';
    }

    function safeJson(text) {
        try { return JSON.parse(text); } catch { return text; }
    }

    function renderTrace(target, data, ok = true) {
        const node = typeof target === 'string' ? $(target) : target;
        node.className = 'result-box ' + (ok ? 'ok' : 'error');
        node.innerHTML = `<pre>${escapeHtml(pretty(data))}</pre>`;
    }

    async function sqsProbe(fail, button) {
        const box = $('#sqs-probe');
        const chip = $('#sqs-probe-state');
        const trace = $('#sqs-trace');
        await withButton(button, async () => {
            box.className = 'probe-box muted';
            box.textContent = fail
                ? 'Sending a probe marked to fail so the worker retries it toward the DLQ…'
                : 'Sending probe to order-work and waiting for the worker receipt…';
            chip.className = 'status-chip neutral';
            chip.textContent = 'Sending';
            try {
                const sent = await api('/dev/probes/sqs' + (fail ? '?fail=true' : ''), {
                    method: 'POST',
                    body: { fail }
                });
                renderTrace(trace, sent, true);
                if (fail) {
                    chip.className = 'status-chip warn';
                    chip.textContent = 'Retrying to DLQ';
                    box.className = 'probe-box';
                    box.innerHTML = `<strong>Failing probe sent</strong> · correlation <code>${escapeHtml(sent.correlationId)}</code>
                        <div class="small muted" style="margin-top:6px">The order worker rejects this message. After ${escapeHtml(state.overview?.services?.find(s => s.id === 'sqs')?.settings?.get?.('max receive count') || '3')} receives, SQS moves it to <code>order-work-dlq</code>. Poll the order worker a few times or wait for retry, then use <em>Redrive DLQ → source</em>.</div>`;
                    loadSqs();
                    loadActivity();
                    return;
                }
                let status = await api('/dev/probes/sqs/' + encodeURIComponent(sent.correlationId));
                for (let attempt = 0; attempt < 8 && !status.received; attempt++) {
                    await sleep(700);
                    await api('/dev/dashboard/workers/order', { method: 'POST' }).catch(() => null);
                    status = await api('/dev/probes/sqs/' + encodeURIComponent(sent.correlationId));
                }
                chip.className = 'status-chip ' + (status.received ? 'ok' : 'warn');
                chip.textContent = status.received ? 'Receipt recorded' : 'Still pending';
                box.className = 'probe-box ' + (status.received ? 'ok' : '');
                box.innerHTML = `<strong>${status.received ? 'Probe processed by the order worker' : 'Probe sent; receipt not observed yet'}</strong>
                    <div class="small muted" style="margin-top:4px">correlation <code>${escapeHtml(status.correlationId)}</code>${status.received ? ' · receipt ' + escapeHtml(status.messageType) + ' at ' + escapeHtml(fmtDateTime(status.processedAt)) : ''}</div>`;
                $('#sqs-trace').className = 'result-box ok';
                renderTrace('#sqs-trace', status, true);
                loadSqs();
                loadActivity();
            } catch (error) {
                chip.className = 'status-chip error';
                chip.textContent = 'Failed';
                box.className = 'probe-box error';
                box.textContent = error.message;
                renderTrace(trace, error.payload || { error: error.message }, false);
            }
        });
    }

    async function sqsRedrive(button) {
        const trace = $('#sqs-trace');
        await withButton(button, async () => {
            try {
                const response = await api('/dev/probes/sqs/redrive', { method: 'POST' });
                renderTrace(trace, response, true);
                toast('DLQ redrive started: ' + response.taskHandle);
                loadSqs();
                loadActivity();
            } catch (error) {
                renderTrace(trace, error.payload || { error: error.message }, false);
                throw error;
            }
        });
    }

    async function runWorker(path, label, traceSelector, button) {
        const trace = $(traceSelector);
        await withButton(button, async () => {
            try {
                const response = await api(path, { method: 'POST' });
                renderTrace(trace, response, response.ok !== false);
                toast(label + ' finished');
                if (state.currentView === 'sqs') loadSqs();
                if (state.currentView === 'sns') loadSns();
                loadActivity();
            } catch (error) {
                renderTrace(trace, error.payload || { error: error.message }, false);
                throw error;
            }
        });
    }

    /* --------------------------------------------------------------------- */
    /* SNS                                                                   */
    /* --------------------------------------------------------------------- */

    async function loadSns() {
        try {
            const overview = await api('/dev/dashboard/sns');
            state.sns = overview;
            renderSns();
        } catch (error) {
            $('#sns-details').innerHTML = `<div class="empty-state">SNS unavailable: ${escapeHtml(error.message)}</div>`;
        }
    }

    function renderSns() {
        const sns = state.sns;
        if (!sns) return;
        const rows = (sns.subscriptions || []).map(sub => `
            <div class="sub-row">
                <div>
                    <span class="status-chip ${sub.pendingConfirmation ? 'warn' : 'ok'}">${sub.pendingConfirmation ? 'Pending' : 'Subscribed'}</span>
                    <code>${escapeHtml(sub.protocol)}</code> → <span class="mono">${escapeHtml(sub.endpoint)}</span>
                </div>
                <div class="small muted">Raw delivery: <strong>${escapeHtml(sub.rawMessageDelivery)}</strong></div>
            </div>`).join('');
        $('#sns-details').innerHTML = `
            <div class="chip-list">
                <span class="chip">Topic: ${escapeHtml(sns.topicName)}</span>
                <span class="chip">Subscriptions: ${escapeHtml((sns.subscriptions || []).length)}</span>
            </div>
            <div class="mono muted" style="margin-bottom:10px">${escapeHtml(sns.topicArn)}</div>
            ${rows || '<div class="empty-state">No subscriptions reported yet. Provisioning runs at startup in the local profile.</div>'}`;
    }

    async function snsProbe(button) {
        const box = $('#sns-probe');
        const chip = $('#sns-probe-state');
        await withButton(button, async () => {
            box.className = 'probe-box muted';
            box.textContent = 'Publishing probe event to order-events…';
            chip.className = 'status-chip neutral';
            chip.textContent = 'Publishing';
            try {
                const sent = await api('/dev/probes/sns', { method: 'POST', body: {} });
                renderTrace('#sns-trace', sent, true);
                let status = sent;
                for (let attempt = 0; attempt < 6 && !(status.timelineProjected && status.emailSent); attempt++) {
                    await sleep(700);
                    await api('/dev/dashboard/workers/timeline', { method: 'POST' }).catch(() => null);
                    await api('/dev/dashboard/workers/notification', { method: 'POST' }).catch(() => null);
                    status = await api('/dev/probes/sns/' + encodeURIComponent(sent.eventId));
                }
                const complete = status.timelineProjected && status.emailSent;
                chip.className = 'status-chip ' + (complete ? 'ok' : status.timelineProjected || status.emailSent ? 'warn' : 'error');
                chip.textContent = complete ? 'Fanout complete' : 'Partial fanout';
                box.className = 'probe-box ' + (complete ? 'ok' : '');
                box.innerHTML = `<strong>Event <code>${escapeHtml(status.eventId)}</code></strong>
                    <div class="small muted" style="margin-top:6px">orderId <code>${escapeHtml(status.orderId || '—')}</code></div>
                    <div class="chip-list" style="margin-top:8px">
                        <span class="chip">Published: ${status.published ? 'yes' : 'no'}</span>
                        <span class="chip">Timeline projected: ${status.timelineProjected ? 'yes' : 'no'}</span>
                        <span class="chip">Email sent: ${status.emailSent ? 'yes' : 'no'}</span>
                    </div>`;
                renderTrace('#sns-trace', status, complete);
                loadSns();
                loadActivity();
            } catch (error) {
                chip.className = 'status-chip error';
                chip.textContent = 'Failed';
                box.className = 'probe-box error';
                box.textContent = error.message;
                renderTrace('#sns-trace', error.payload || { error: error.message }, false);
            }
        });
    }

    /* --------------------------------------------------------------------- */
    /* DynamoDB                                                              */
    /* --------------------------------------------------------------------- */

    async function loadDynamodb() {
        try {
            const overview = await api('/dev/dashboard/dynamodb');
            state.dynamodb = overview;
            renderDynamodb();
        } catch (error) {
            $('#dynamodb-recent').innerHTML = `<div class="empty-state">DynamoDB unavailable: ${escapeHtml(error.message)}</div>`;
            $('#dynamodb-stats').innerHTML = '';
        }
    }

    function renderDynamodb() {
        const data = state.dynamodb;
        if (!data) return;
        $('#dynamodb-stats').innerHTML = [
            stat('Table', data.tableName, 'partition key orderId · sort key eventKey', 'blue'),
            stat('Status', data.tableStatus, 'DescribeTable'),
            stat('Item count', data.itemCount ?? '—', 'emulator reported'),
            stat('Recent items', (data.recentItems || []).length, 'latest scan')
        ].join('');

        const items = data.recentItems || [];
        $('#dynamodb-recent').innerHTML = items.length === 0
            ? '<div class="empty-state">No timeline events stored yet.</div>'
            : `<table class="data">
                <thead><tr><th>Order</th><th>Type</th><th>Status</th><th>Event key</th><th>Occurred</th><th></th></tr></thead>
                <tbody>${items.map(item => `
                    <tr>
                        <td class="mono">${escapeHtml(item.orderId)}</td>
                        <td>${escapeHtml(item.eventType)}</td>
                        <td><span class="status-chip ${statusClass(item.status)}">${escapeHtml(item.status)}</span></td>
                        <td class="mono">${escapeHtml(item.eventKey)}</td>
                        <td>${escapeHtml(fmtDateTime(item.occurredAt))}</td>
                        <td><button class="btn small ghost" data-action="dynamo-use-order" data-order-id="${escapeHtml(item.orderId)}">Query</button></td>
                    </tr>`).join('')}
                </tbody></table>`;
    }

    async function runDynamoProbe(event) {
        event.preventDefault();
        const input = $('#dynamo-probe-order');
        const result = $('#dynamo-probe-result');
        const orderId = input.value.trim();
        result.className = 'result-box';
        result.textContent = 'Writing probe item…';
        try {
            const response = await api('/dev/dashboard/dynamodb/probe', {
                method: 'POST',
                body: orderId ? { orderId } : {}
            });
            result.className = 'result-box ok';
            result.innerHTML = `<strong>${escapeHtml(response.message)}</strong><pre>${escapeHtml(pretty(response))}</pre>`;
            loadDynamodb();
            loadActivity();
        } catch (error) {
            result.className = 'result-box error';
            result.textContent = error.message;
        }
    }

    async function runDynamoTimelineQuery(orderId) {
        const input = $('#dynamo-query-order');
        const result = $('#dynamo-query-result');
        const id = (orderId || input.value || '').trim();
        if (!id) {
            result.className = 'result-box error';
            result.textContent = 'Enter an order ID first.';
            return;
        }
        input.value = id;
        result.className = 'result-box';
        result.textContent = 'Querying timeline items…';
        try {
            const entries = await api('/dev/dashboard/dynamodb/timeline?orderId=' + encodeURIComponent(id));
            result.className = 'result-box ' + (entries.length ? 'ok' : '');
            result.innerHTML = entries.length
                ? `<strong>${entries.length} timeline item(s)</strong> for <code>${escapeHtml(id)}</code>
                    <div class="timeline-list" style="margin-top:8px">${entries.map(item => `
                        <div class="timeline-item">
                            <strong>${escapeHtml(item.eventType)} · ${escapeHtml(item.status)}</strong>
                            <small>${escapeHtml(item.eventKey)} · ${escapeHtml(fmtDateTime(item.occurredAt))}</small>
                        </div>`).join('')}</div>`
                : `<span class="muted">No timeline items found for <code>${escapeHtml(id)}</code>.</span>`;
        } catch (error) {
            result.className = 'result-box error';
            result.textContent = error.message;
        }
    }

    /* --------------------------------------------------------------------- */
    /* S3                                                                    */
    /* --------------------------------------------------------------------- */

    async function loadS3() {
        try {
            const overview = await api('/dev/dashboard/s3');
            state.s3 = overview;
            renderS3();
        } catch (error) {
            $('#s3-objects').innerHTML = `<div class="empty-state">S3 unavailable: ${escapeHtml(error.message)}</div>`;
            $('#s3-stats').innerHTML = '';
        }
    }

    function renderS3() {
        const data = state.s3;
        if (!data) return;
        $('#s3-stats').innerHTML = [
            stat('Bucket', data.bucket, 'private document bucket', 'green'),
            stat('Objects', data.objectCount, 'listed in bucket'),
            stat('Presign TTL', data.presignTtlSeconds + 's', 'short-lived download URLs'),
            stat('Prefix', 'probes/ + invoices/', 'invoice JSON and probes')
        ].join('');
        const objects = data.objects || [];
        $('#s3-objects').innerHTML = objects.length === 0
            ? '<div class="empty-state">Bucket is empty. Upload a probe or create an invoice.</div>'
            : `<table class="data">
                <thead><tr><th>Object key</th><th>Size</th><th>Modified</th><th></th></tr></thead>
                <tbody>${objects.map(object => `
                    <tr>
                        <td class="mono">${escapeHtml(object.key)}</td>
                        <td>${escapeHtml(object.sizeBytes)} B</td>
                        <td>${escapeHtml(fmtDateTime(object.lastModified))}</td>
                        <td><a class="btn small ghost" href="${escapeHtml(object.presignedUrl)}" target="_blank" rel="noopener">Presigned download ↗</a></td>
                    </tr>`).join('')}
                </tbody></table>`;
    }

    async function runS3Probe(button) {
        const result = $('#s3-probe-result');
        await withButton(button, async () => {
            result.className = 'result-box';
            result.textContent = 'Uploading probe object…';
            try {
                const response = await api('/dev/dashboard/s3/probe', { method: 'POST' });
                result.className = 'result-box ok';
                const data = response.data || {};
                result.innerHTML = `<strong>${escapeHtml(response.message)}</strong>
                    <div class="small muted" style="margin-top:4px">bucket <code>${escapeHtml(data.bucket)}</code> · key <code>${escapeHtml(data.objectKey)}</code></div>
                    <div style="margin-top:8px"><a class="btn small primary" href="${escapeHtml(data.presignedUrl)}" target="_blank" rel="noopener">Open presigned URL ↗</a></div>
                    <pre>${escapeHtml(pretty(response))}</pre>`;
                toast('S3 probe uploaded');
                loadS3();
                loadActivity();
            } catch (error) {
                result.className = 'result-box error';
                result.textContent = error.message;
            }
        });
    }

    async function createInvoice(orderId, resultNode) {
        resultNode.className = 'result-box';
        resultNode.textContent = 'Storing invoice JSON in S3 and presigning…';
        try {
            const response = await api('/dev/dashboard/s3/invoice', {
                method: 'POST',
                body: { orderId }
            });
            const data = response.data || {};
            const url = data.invoiceUrl && (data.invoiceUrl.presignedUrl || data.invoiceUrl.url);
            resultNode.className = 'result-box ok';
            resultNode.innerHTML = `<strong>${escapeHtml(response.message)}</strong>
                <div class="small muted" style="margin-top:4px">order <code>${escapeHtml(orderId)}</code> · key <code>${escapeHtml(data.invoice?.objectKey || '—')}</code></div>
                ${url ? `<div style="margin-top:8px"><a class="btn small primary" href="${escapeHtml(url)}" target="_blank" rel="noopener">Open presigned invoice ↗</a></div>` : ''}
                <pre>${escapeHtml(pretty(response))}</pre>`;
            toast('Invoice created for ' + orderId);
            loadS3();
            loadActivity();
        } catch (error) {
            resultNode.className = 'result-box error';
            resultNode.textContent = error.message;
        }
    }

    /* --------------------------------------------------------------------- */
    /* SES                                                                   */
    /* --------------------------------------------------------------------- */

    async function loadSes() {
        try {
            const overview = await api('/dev/dashboard/ses');
            state.ses = overview;
            renderSes();
        } catch (error) {
            $('#ses-captures').innerHTML = `<div class="empty-state">SES unavailable: ${escapeHtml(error.message)}</div>`;
            $('#ses-stats').innerHTML = '';
        }
    }

    function renderSes() {
        const data = state.ses;
        if (!data) return;
        const captures = data.capturedEmails || [];
        $('#ses-stats').innerHTML = [
            stat('From identity', data.fromAddress, 'verified source address', 'purple'),
            stat('Default recipient', data.toAddress, 'used when no recipient given'),
            stat('Verified identities', (data.verifiedIdentities || []).length, 'ListIdentities'),
            stat('Captured emails', captures.length, '/_aws/ses inbox')
        ].join('');

        $('#ses-identities').innerHTML = (data.verifiedIdentities || [])
            .map(identity => `<span class="chip">${escapeHtml(identity)}</span>`).join('')
            || '<span class="muted small">No verified identities reported.</span>';

        $('#ses-captures').innerHTML = captures.length === 0
            ? '<div class="empty-state">No captured emails yet. Send a test email or run the order journey.</div>'
            : captures.map(email => `
                <article class="email-card">
                    <div class="email-head">
                        <strong>${escapeHtml(email.subject || '(no subject)')}</strong>
                        <span class="small muted">${escapeHtml(fmtDateTime(email.timestamp))}</span>
                    </div>
                    <p>From <code>${escapeHtml(email.source)}</code> to <code>${escapeHtml((email.destinations || []).join(', ') || '—')}</code></p>
                    <div class="email-body">${escapeHtml(email.textBody || email.htmlBody || '(empty body)')}</div>
                </article>`).join('');
    }

    async function sendSesProbe(event) {
        event.preventDefault();
        const button = event.submitter || $('#ses-probe-form button[type="submit"]');
        const result = $('#ses-probe-result');
        await withButton(button, async () => {
            const payload = {
                toAddress: $('#ses-to').value.trim() || null,
                subject: $('#ses-subject').value.trim() || null,
                message: $('#ses-message').value.trim() || null
            };
            result.className = 'result-box';
            result.textContent = 'Submitting email to SES…';
            try {
                const response = await api('/dev/dashboard/ses/probe', { method: 'POST', body: payload });
                const data = response.data || {};
                result.className = 'result-box ok';
                result.innerHTML = `<strong>${escapeHtml(response.message)}</strong>
                    <div class="small muted" style="margin-top:4px">messageId <code>${escapeHtml(data.messageId)}</code> → ${escapeHtml(data.to)}</div>
                    <pre>${escapeHtml(pretty(response))}</pre>`;
                toast('SES test email sent');
                loadSes();
                loadActivity();
            } catch (error) {
                result.className = 'result-box error';
                result.textContent = error.message;
            }
        });
    }

    /* --------------------------------------------------------------------- */
    /* Security & Platform                                                   */
    /* --------------------------------------------------------------------- */

    async function loadPlatform() {
        try {
            const overview = await api('/dev/dashboard/platform');
            state.platform = overview;
            renderPlatform();
        } catch (error) {
            $('#platform-stats').innerHTML = '';
            $('#platform-rds').className = 'probe-box error';
            $('#platform-rds').textContent = 'Platform unavailable: ' + error.message;
            $('#platform-identity').className = 'probe-box error';
            $('#platform-identity').textContent = 'Platform unavailable: ' + error.message;
            $('#platform-secrets').innerHTML = '';
            $('#platform-parameters').innerHTML = '';
            $('#platform-kms').innerHTML = '';
            $('#platform-rds-state').className = 'status-chip error';
            $('#platform-rds-state').textContent = 'unavailable';
        }
    }

    function renderPlatform() {
        const data = state.platform;
        if (!data) return;
        const rds = data.rds || {};
        const secrets = data.secrets || {};
        const params = data.parameters || {};
        const kms = data.kms || {};
        const identity = data.identity || {};
        const roles = data.roles || [];
        const secretRows = secrets.secrets || [];
        const readableSecrets = secretRows.filter(secret => secret.read).length;
        const availableRoles = roles.filter(role => role.available).length;
        const endpoint = rds.available && rds.endpointAddress
            ? rds.endpointAddress + ':' + rds.endpointPort : 'endpoint unavailable';

        $('#platform-stats').innerHTML = [
            stat('RDS MySQL', rds.available ? 'available' : (rds.status || 'unavailable'),
                rds.engine || 'engine unknown', rds.available ? 'green' : ''),
            stat('Secrets Manager', readableSecrets + ' / ' + secretRows.length,
                'readable · values never returned', readableSecrets === secretRows.length && secretRows.length > 0 ? 'green' : ''),
            stat('SSM Parameter Store', params.ok ? 'loaded' : 'unavailable',
                'TTL cache ' + (params.cacheTtlSeconds ?? '—') + 's'),
            stat('KMS', kms.available ? (kms.enabled ? 'enabled' : 'disabled') : 'unavailable',
                kms.keyAlias || 'no key alias', kms.available ? 'purple' : ''),
            stat('STS / IAM', identity.available ? 'identified' : 'unavailable',
                availableRoles + ' / ' + roles.length + ' workload roles', identity.available ? 'blue' : '')
        ].join('');

        const rdsChip = $('#platform-rds-state');
        rdsChip.className = 'status-chip ' + (rds.available ? 'ok' : statusClass(rds.status || 'unavailable'));
        rdsChip.textContent = rds.status || (rds.available ? 'available' : 'unavailable');
        $('#platform-rds').className = 'probe-box ' + (rds.available ? 'ok' : '');
        $('#platform-rds').innerHTML = rds.available
            ? `<div class="chip-list">
                    <span class="chip">${escapeHtml(rds.instanceIdentifier)}</span>
                    <span class="chip">${escapeHtml(endpoint)}</span>
                    <span class="chip">${escapeHtml(rds.engine)} ${escapeHtml(rds.engineVersion || '')}</span>
                    <span class="chip">${escapeHtml(rds.instanceClass || '—')}</span>
                    <span class="chip">database ${escapeHtml(rds.databaseName || '—')}</span>
                    <span class="chip">managed datasource: ${escapeHtml(rds.managed ? 'yes' : 'no')}</span>
                </div>
                <div class="small muted" style="margin-top:8px">Spring Data JPA connects to the returned endpoint and port; schema is owned by Flyway.</div>`
            : `<strong>RDS instance ${escapeHtml(rds.instanceIdentifier || '—')}</strong>
                <div class="small muted" style="margin-top:6px">status ${escapeHtml(rds.status || 'unavailable')} · managed datasource: ${escapeHtml(rds.managed ? 'yes' : 'no')}</div>`;

        $('#platform-identity').className = 'probe-box ' + (identity.available ? 'ok' : 'error');
        $('#platform-identity').innerHTML = `
            <div class="chip-list">
                <span class="chip">account ${escapeHtml(identity.account || '—')}</span>
                <span class="chip">userId ${escapeHtml(identity.userId || '—')}</span>
            </div>
            <div class="small mono" style="margin-top:8px;word-break:break-all">${escapeHtml(identity.arn || 'STS unavailable')}</div>
            <div class="role-list" style="margin-top:12px">
                ${roles.length ? roles.map(role => `
                    <div class="sub-row">
                        <div>
                            <span class="status-chip ${role.available ? 'ok' : 'error'}">${role.available ? 'present' : 'missing'}</span>
                            <strong>${escapeHtml(role.roleName)}</strong>
                            <div class="small muted mono" style="word-break:break-all">${escapeHtml(role.arn || '—')}</div>
                        </div>
                        <div class="small muted">${(role.inlinePolicies || []).map(policy => `<code>${escapeHtml(policy)}</code>`).join(' ') || 'no inline policies'}</div>
                    </div>`).join('') : '<div class="empty-state">No IAM roles reported.</div>'}
            </div>`;

        $('#platform-secrets').innerHTML = secretRows.length
            ? secretRows.map(secret => `
                <div class="sub-row">
                    <div>
                        <span class="status-chip ${secret.read ? 'ok' : 'error'}">${secret.read ? 'readable' : 'unreadable'}</span>
                        <code>${escapeHtml(secret.secretId)}</code>
                    </div>
                    <div class="small muted">loaded at startup: <strong>${escapeHtml(secret.loadedAtStartup)}</strong></div>
                </div>`).join('')
            : '<div class="empty-state">No secrets configured.</div>';

        $('#platform-parameters').innerHTML = `
            <div class="chip-list">
                <span class="chip">max order quantity: <strong>${escapeHtml(params.maxOrderQuantity ?? '—')}</strong></span>
                <span class="chip">cache TTL: ${escapeHtml(params.cacheTtlSeconds ?? '—')}s</span>
            </div>
            <div class="small muted" style="margin-top:8px"><code>${escapeHtml(params.maxOrderQuantityParameter || '—')}</code></div>
            <div class="probe-box" style="margin-top:10px"><strong>Notification subject template</strong>
                <div class="small" style="margin-top:4px">${escapeHtml(params.notificationSubjectTemplate || '—')}</div>
                <div class="small muted" style="margin-top:4px"><code>${escapeHtml(params.notificationSubjectTemplateParameter || '—')}</code></div>
            </div>`;

        $('#platform-kms').innerHTML = kms.available
            ? `<div class="chip-list">
                    <span class="chip">key alias ${escapeHtml(kms.keyAlias)}</span>
                    <span class="chip">key ID ${escapeHtml(kms.keyId)}</span>
                    <span class="chip">${kms.enabled ? 'enabled' : 'disabled'}</span>
                </div>
                <div class="small muted" style="margin-top:8px">${escapeHtml(kms.description || '—')}</div>
                <div class="small mono muted" style="margin-top:4px;word-break:break-all">${escapeHtml(kms.arn || '—')}</div>`
            : `<span class="muted">KMS key ${escapeHtml(kms.keyAlias || '—')} is unavailable.</span>`;
    }

    async function runPlatformProbe(path, method, button, label) {
        const trace = $('#platform-trace');
        const result = $('#platform-probe-result');
        await withButton(button, async () => {
            trace.className = 'trace-empty muted';
            trace.textContent = (label || 'Probe') + ' running…';
            result.className = 'result-box muted';
            result.textContent = (label || 'Probe') + ' running…';
            try {
                const response = await api(path, { method });
                renderTrace(trace, response, response.ok !== false);
                result.className = 'result-box ' + (response.ok === false ? 'error' : 'ok');
                result.innerHTML = `<strong>${escapeHtml(label || 'Probe')} succeeded</strong>
                    <pre>${escapeHtml(pretty(response))}</pre>`;
                toast((label || 'Probe') + ' completed');
                loadPlatform();
                loadActivity();
            } catch (error) {
                renderTrace(trace, error.payload || { error: error.message }, false);
                result.className = 'result-box error';
                result.textContent = (label || 'Probe') + ' failed: ' + error.message;
                loadPlatform();
                loadActivity();
            }
        });
    }

    /* --------------------------------------------------------------------- */
    /* Phase 6: EventBridge, Cognito, and CloudWatch                         */
    /* --------------------------------------------------------------------- */

    async function loadPhase6() {
        try {
            state.phase6 = await api('/dev/dashboard/phase6');
            renderPhase6();
        } catch (error) {
            $('#phase6-stats').innerHTML = '';
            $('#phase6-eventbridge').className = 'probe-box error';
            $('#phase6-eventbridge').textContent = 'Phase 6 status unavailable: ' + error.message;
            $('#phase6-cognito').className = 'probe-box error';
            $('#phase6-cognito').textContent = error.message;
        }
    }

    function renderPhase6() {
        const data = state.phase6;
        if (!data) return;
        const expiry = data.expiry || {};
        const rule = expiry.rule || {};
        const cognito = data.cognito || {};
        const cloudWatch = data.cloudWatch || {};
        $('#phase6-stats').innerHTML = [
            stat('EventBridge expiry', expiry.enabled ? (rule.available ? rule.state : 'configured') : 'disabled',
                expiry.scheduleExpression || 'no schedule', expiry.enabled ? 'green' : ''),
            stat('Cognito', cognito.enabled ? 'enabled' : 'disabled',
                cognito.userPoolName || 'no pool', cognito.enabled ? 'purple' : ''),
            stat('CloudWatch Logs', cloudWatch.logGroup || 'configured',
                cloudWatch.logStream || 'no stream', 'blue')
        ].join('');
        const eventChip = $('#phase6-eventbridge-state');
        eventChip.className = 'status-chip ' + (expiry.enabled ? (rule.available ? 'ok' : 'info') : 'neutral');
        eventChip.textContent = expiry.enabled ? (rule.state || 'configured') : 'disabled';
        $('#phase6-eventbridge').className = 'probe-box ' + (rule.available ? 'ok' : '');
        $('#phase6-eventbridge').innerHTML = `<div class="chip-list">
                <span class="chip">rule <code>${escapeHtml(expiry.ruleName || '—')}</code></span>
                <span class="chip">schedule ${escapeHtml(expiry.scheduleExpression || '—')}</span>
                <span class="chip">reservation TTL ${escapeHtml(expiry.reservationTtl || '—')}</span>
                <span class="chip">queue <code>${escapeHtml(expiry.queue || '—')}</code></span>
                <span class="chip">DLQ <code>${escapeHtml(expiry.deadLetterQueue || '—')}</code></span>
            </div>
            <div class="small muted" style="margin-top:8px">Rule target(s): ${escapeHtml((rule.targets || []).join(', ') || 'not available')}</div>`;
        const cognitoChip = $('#phase6-cognito-state');
        cognitoChip.className = 'status-chip ' + (cognito.enabled ? 'ok' : 'neutral');
        cognitoChip.textContent = cognito.enabled ? 'enabled' : 'disabled';
        $('#phase6-cognito').className = 'probe-box ' + (cognito.enabled ? 'ok' : '');
        $('#phase6-cognito').innerHTML = `<div class="chip-list">
                <span class="chip">pool ${escapeHtml(cognito.userPoolId || cognito.userPoolName || '—')}</span>
                <span class="chip">client ${escapeHtml(cognito.appClientId || cognito.appClientName || '—')}</span>
            </div><div class="small mono muted" style="margin-top:8px;word-break:break-all">issuer ${escapeHtml(cognito.issuer || 'not configured')}</div>
            <div class="small muted" style="margin-top:8px">Order create, read, and cancel require an access token whose subject matches the customer ID.</div>`;
        $('#phase6-cloudwatch').innerHTML = `<div class="chip-list"><span class="chip">log group <code>${escapeHtml(cloudWatch.logGroup || '—')}</code></span><span class="chip">stream <code>${escapeHtml(cloudWatch.logStream || '—')}</code></span></div>`;
        $('#phase6-raw').innerHTML = `<pre class="json">${escapeHtml(pretty(data))}</pre>`;
    }

    async function triggerExpiry(button) {
        await withButton(button, async () => {
            const target = $('#phase6-expiry-result');
            target.className = 'result-box';
            target.textContent = 'Queueing a reservation expiry tick…';
            try {
                const result = await api('/dev/dashboard/phase6/expiry/trigger', { method: 'POST' });
                target.className = 'result-box ok';
                target.innerHTML = `<strong>Expiry tick queued</strong><div class="small muted">${escapeHtml(result.queue)} · message ${escapeHtml(result.messageId)}</div>`;
                toast('Reservation expiry tick queued');
                loadActivity();
            } catch (error) {
                target.className = 'result-box error';
                target.textContent = error.message;
            }
        });
    }

    async function runCloudWatchProbe(button) {
        await withButton(button, async () => {
            const target = $('#phase6-cloudwatch-result');
            target.className = 'result-box';
            target.textContent = 'Writing a CloudWatch Logs event…';
            try {
                const result = await api('/dev/probes/cloudwatch', { method: 'POST' });
                target.className = 'result-box ok';
                target.innerHTML = `<strong>Log event written</strong><div class="small muted">${escapeHtml(result.logGroup)} / ${escapeHtml(result.logStream)} · event ${escapeHtml(result.eventId)}</div>`;
                toast('CloudWatch Logs probe written');
                loadActivity();
            } catch (error) {
                target.className = 'result-box error';
                target.textContent = error.message;
            }
        });
    }

    async function createCognitoUser(event) {
        event.preventDefault();
        const button = event.submitter || $('#cognito-signup-form button[type="submit"]');
        await withButton(button, async () => {
            const username = $('#cognito-username').value.trim();
            const result = $('#cognito-token-result');
            result.className = 'result-box';
            result.textContent = 'Creating Cognito user…';
            try {
                const created = await api('/dev/dashboard/cognito/users', {
                    method: 'POST',
                    body: { username, email: $('#cognito-email').value.trim(), password: $('#cognito-password').value }
                });
                $('#cognito-auth-username').value = username;
                $('#cognito-auth-password').value = $('#cognito-password').value;
                result.className = 'result-box ok';
                result.innerHTML = `<strong>User created</strong><div class="small muted">subject ${escapeHtml(created.userSub)} · confirmed ${escapeHtml(created.confirmed)}</div>`;
                toast('Cognito user created');
            } catch (error) {
                result.className = 'result-box error';
                result.textContent = error.message;
            }
        });
    }

    async function confirmCognitoUser(button) {
        await withButton(button, async () => {
            const username = $('#cognito-auth-username').value.trim();
            const result = $('#cognito-token-result');
            try {
                const confirmed = await api('/dev/dashboard/cognito/users/confirm', {
                    method: 'POST', body: { username }
                });
                result.className = 'result-box ok';
                result.innerHTML = `<strong>User confirmed</strong><div class="small muted">${escapeHtml(confirmed.username)}</div>`;
                toast('Cognito user confirmed');
            } catch (error) {
                result.className = 'result-box error';
                result.textContent = error.message;
            }
        });
    }

    async function getCognitoToken(button) {
        await withButton(button, async () => {
            const result = $('#cognito-token-result');
            result.className = 'result-box';
            result.textContent = 'Authenticating with Cognito…';
            try {
                const response = await api('/dev/dashboard/cognito/token', {
                    method: 'POST',
                    body: { username: $('#cognito-auth-username').value.trim(), password: $('#cognito-auth-password').value }
                });
                const claims = JSON.parse(atob(response.value.split('.')[1].replaceAll('-', '+').replaceAll('_', '/')));
                result.className = 'result-box ok';
                result.innerHTML = `<strong>Access token ready</strong><div class="small muted">customer ID (sub): <code>${escapeHtml(claims.sub || '—')}</code> · expires in ${escapeHtml(response.expiresInSeconds)}s</div><textarea readonly rows="5" style="width:100%;margin-top:8px">${escapeHtml(response.value)}</textarea><button class="btn small" data-action="cognito-copy-token" style="margin-top:8px">Copy token</button>`;
                result.dataset.token = response.value;
                result.dataset.customerId = claims.sub || '';
                toast('Cognito access token ready');
            } catch (error) {
                result.className = 'result-box error';
                result.textContent = error.message;
            }
        });
    }

    /* --------------------------------------------------------------------- */
    /* Phase 7: ECR, EKS, and Helm deployment status                          */
    /* --------------------------------------------------------------------- */

    async function loadDeployment() {
        try {
            state.deployment = await api('/dev/dashboard/deployment');
            renderDeployment();
        } catch (error) {
            $('#deployment-stats').innerHTML = '';
            $('#deployment-ecr').className = 'probe-box error';
            $('#deployment-ecr').textContent = error.message;
            $('#deployment-eks').className = 'probe-box error';
            $('#deployment-eks').textContent = error.message;
            $('#deployment-k8s').textContent = error.message;
        }
    }

    function renderDeployment() {
        const data = state.deployment;
        if (!data) return;
        const cluster = data.cluster || {};
        const repository = data.repository || {};
        const kubernetes = data.kubernetes || {};
        const deployments = kubernetes.deployments || [];
        const apiDeployment = deployments.find(item => item.name === 'flashsale-api');
        const workerDeployment = deployments.find(item => item.name === 'flashsale-worker');
        const replicasReady = deployments.length > 0 && deployments.every(item => item.readyReplicas >= item.desiredReplicas);
        $('#deployment-stats').innerHTML = [
            stat('ECR image', repository.latestTag || 'none', repository.available ? repository.repositoryUri : 'repository unavailable', repository.latestTag ? 'green' : ''),
            stat('EKS cluster', cluster.status || 'unavailable', data.clusterName || '—', cluster.available ? 'purple' : ''),
            stat('API rollout', apiDeployment ? `${apiDeployment.readyReplicas} / ${apiDeployment.desiredReplicas}` : 'not found', apiDeployment ? 'ready replicas' : data.namespace, apiDeployment?.readyReplicas > 0 ? 'green' : ''),
            stat('Worker rollout', workerDeployment ? `${workerDeployment.readyReplicas} / ${workerDeployment.desiredReplicas}` : 'not found', workerDeployment ? 'ready replicas' : data.namespace, workerDeployment?.readyReplicas > 0 ? 'green' : '')
        ].join('');
        $('#deployment-ecr-state').className = 'status-chip ' + (repository.latestTag ? 'ok' : (repository.available ? 'info' : 'error'));
        $('#deployment-ecr-state').textContent = repository.latestTag ? 'image available' : (repository.available ? 'empty' : 'unavailable');
        $('#deployment-ecr').className = 'probe-box ' + (repository.available ? 'ok' : '');
        $('#deployment-ecr').innerHTML = `<div class="chip-list"><span class="chip">repository <code>${escapeHtml(repository.repositoryUri || '—')}</code></span><span class="chip">tag ${escapeHtml(repository.latestTag || '—')}</span></div><div class="small mono muted" style="margin-top:8px;word-break:break-all">digest ${escapeHtml(repository.imageDigest || '—')}</div><div class="small muted" style="margin-top:6px">pushed ${escapeHtml(repository.pushedAt || '—')}</div>`;
        $('#deployment-eks-state').className = 'status-chip ' + (cluster.available && cluster.status === 'ACTIVE' ? 'ok' : 'info');
        $('#deployment-eks-state').textContent = cluster.status || 'unavailable';
        $('#deployment-eks').className = 'probe-box ' + (cluster.available ? 'ok' : '');
        $('#deployment-eks').innerHTML = `<div class="chip-list"><span class="chip">cluster <code>${escapeHtml(data.clusterName || '—')}</code></span><span class="chip">namespace ${escapeHtml(data.namespace || '—')}</span><span class="chip">Kubernetes ${escapeHtml(cluster.version || '—')}</span></div><div class="small mono muted" style="margin-top:8px;word-break:break-all">${escapeHtml(cluster.endpoint || 'endpoint unavailable')}</div>`;
        $('#deployment-k8s-state').className = 'status-chip ' + (kubernetes.available && replicasReady ? 'ok' : (kubernetes.available ? 'warn' : 'error'));
        $('#deployment-k8s-state').textContent = kubernetes.available ? (replicasReady ? 'rollout ready' : 'rollout pending') : 'not connected';
        $('#deployment-k8s').innerHTML = deployments.length
            ? `<table class="data"><thead><tr><th>Deployment</th><th>Ready</th><th>Available</th><th>Image</th><th>Created</th></tr></thead><tbody>${deployments.map(item => `<tr><td><code>${escapeHtml(item.name)}</code></td><td><span class="status-chip ${item.readyReplicas >= item.desiredReplicas ? 'ok' : 'warn'}">${escapeHtml(item.readyReplicas)} / ${escapeHtml(item.desiredReplicas)}</span></td><td>${escapeHtml(item.availableReplicas)}</td><td class="mono">${escapeHtml((item.images || []).join(', '))}</td><td>${escapeHtml(item.createdAt || '—')}</td></tr>`).join('')}</tbody></table>`
            : `<div class="empty-state">${escapeHtml(kubernetes.message || 'No deployments found.')}</div>`;
        const processSteps = [
            { label: 'Build and publish image to Floci ECR', ok: Boolean(repository.latestTag), detail: repository.latestTag ? `${repository.latestTag} · ${repository.imageDigest || ''}` : 'Waiting for an image tag in the configured repository.' },
            { label: 'Start Floci EKS cluster', ok: cluster.available && cluster.status === 'ACTIVE', detail: cluster.available ? `${cluster.clusterName || data.clusterName} · ${cluster.status}` : 'Cluster metadata is not available yet.' },
            { label: 'Roll out API deployment with Helm', ok: Boolean(apiDeployment && apiDeployment.readyReplicas >= apiDeployment.desiredReplicas), detail: apiDeployment ? `${apiDeployment.readyReplicas} / ${apiDeployment.desiredReplicas} replicas ready` : 'flashsale-api deployment not found in this namespace.' },
            { label: 'Roll out worker deployment with Helm', ok: Boolean(workerDeployment && workerDeployment.readyReplicas >= workerDeployment.desiredReplicas), detail: workerDeployment ? `${workerDeployment.readyReplicas} / ${workerDeployment.desiredReplicas} replicas ready` : 'flashsale-worker deployment not found in this namespace.' }
        ];
        $('#deployment-process').innerHTML = processSteps.map((step, index) => `<div class="step-card ${step.ok ? 'ok' : 'pending'}"><div class="step-head"><strong>${index + 1}. ${escapeHtml(step.label)}</strong><span class="status-chip ${step.ok ? 'ok' : 'info'}">${step.ok ? 'complete' : 'pending'}</span></div><div class="step-detail">${escapeHtml(step.detail)}</div></div>`).join('');
    }

    /* --------------------------------------------------------------------- */
    /* Journey                                                               */
    /* --------------------------------------------------------------------- */

    async function runJourney(event) {
        event.preventDefault();
        const button = $('#journey-submit');
        const payload = {
            customerId: $('#journey-customer').value.trim(),
            productName: $('#journey-product').value.trim(),
            priceCents: Number($('#journey-price').value),
            quantity: Number($('#journey-quantity').value)
        };
        $('#journey-running').classList.remove('hidden');
        $('#journey-content').classList.add('hidden');
        await withButton(button, async () => {
            try {
                const result = await api('/dev/dashboard/journey', { method: 'POST', body: payload });
                state.journey = result;
                renderJourney(result);
                toast(result.ok ? 'Order journey completed across all AWS services' : 'Journey finished with pending steps',
                    result.ok ? 'ok' : 'error');
                loadOverview();
                loadActivity();
            } catch (error) {
                toast('Journey failed: ' + error.message, 'error');
                const content = $('#journey-content');
                content.classList.remove('hidden');
                $('#journey-summary').innerHTML = `<div class="stat error" style="grid-column:span 4">
                    <div class="stat-label">Journey error</div>
                    <div class="stat-value" style="font-size:15px">${escapeHtml(error.message)}</div>
                    <div class="stat-hint">Check that MySQL, Redis, and Floci are running and messaging is enabled.</div>
                </div>`;
                $('#journey-steps').innerHTML = '';
                $('#journey-timeline').innerHTML = '';
                $('#journey-artifacts').innerHTML = '';
                $('#journey-raw').textContent = pretty(error.payload || { error: error.message });
            } finally {
                $('#journey-running').classList.add('hidden');
            }
        });
    }

    function renderJourney(result) {
        const content = $('#journey-content');
        content.classList.remove('hidden');
        const okSteps = (result.steps || []).filter(step => step.status === 'ok').length;
        $('#journey-summary').innerHTML = [
            `<div class="stat ${result.ok ? 'ok' : 'error'}">
                <div class="stat-label">Journey</div>
                <div class="stat-value">${result.ok ? 'Complete' : 'Pending'}</div>
                <div class="stat-hint">${escapeHtml(okSteps)} / ${escapeHtml((result.steps || []).length)} steps ok</div>
            </div>`,
            stat('Order', result.order?.id || '—', result.order ? result.order.status + ' · qty ' + result.order.quantity : 'not created', 'blue'),
            stat('Duration', result.durationMs + ' ms', 'end-to-end orchestration'),
            stat('Artifacts', (result.timeline || []).length + ' events', (result.emails || []).length + ' email(s) · invoice in S3', 'purple')
        ].join('');

        $('#journey-steps').innerHTML = (result.steps || []).map((step, index) => `
            <div class="step-card ${escapeHtml(step.status)}">
                <div class="step-head">
                    <strong>${index + 1}. ${escapeHtml(step.label)}</strong>
                    <span class="status-chip ${statusClass(step.status)}">${escapeHtml(step.status)}</span>
                </div>
                <div class="step-detail">${escapeHtml(step.detail)}</div>
                <div class="step-meta">
                    <span class="badge">${escapeHtml(step.durationMs ?? 0)} ms</span>
                </div>
                ${step.data ? `<details class="raw-details"><summary>Step payload</summary><pre>${escapeHtml(pretty(step.data))}</pre></details>` : ''}
            </div>`).join('');

        const timeline = result.timeline || [];
        $('#journey-timeline').innerHTML = timeline.length
            ? timeline.map(entry => `<div class="timeline-item">
                    <strong>${escapeHtml(entry.eventType)} · ${escapeHtml(entry.status)}</strong>
                    <small>${escapeHtml(entry.eventKey)} · ${escapeHtml(fmtDateTime(entry.occurredAt))}</small>
                </div>`).join('')
            : '<div class="empty-state">No timeline entries were projected.</div>';

        const invoice = result.invoice;
        const invoiceUrl = result.invoiceUrl;
        const emails = result.emails || [];
        $('#journey-artifacts').innerHTML = `
            <div class="artifact-block">
                <h4>S3 invoice</h4>
                <p>Bucket <code>${escapeHtml(invoice?.bucket || '—')}</code></p>
                <p>Object key <code>${escapeHtml(invoice?.objectKey || '—')}</code></p>
                ${invoiceUrl?.presignedUrl ? `<div style="margin-top:8px"><a class="btn small primary" href="${escapeHtml(invoiceUrl.presignedUrl)}" target="_blank" rel="noopener">Open presigned invoice ↗</a></div>` : ''}
            </div>
            <div class="artifact-block">
                <h4>Captured email(s)</h4>
                ${emails.length ? emails.map(email => `
                    <p><strong>${escapeHtml(email.subject || '(no subject)')}</strong></p>
                    <p>${escapeHtml((email.destinations || []).join(', '))} · ${escapeHtml(fmtDateTime(email.timestamp))}</p>
                    <div class="email-body">${escapeHtml(email.textBody || '')}</div>
                `).join('') : '<p class="muted">No email captured for this order.</p>'}
            </div>`;

        $('#journey-raw').textContent = pretty(result);
    }

    /* --------------------------------------------------------------------- */
    /* Wiring                                                                */
    /* --------------------------------------------------------------------- */

    document.addEventListener('click', event => {
        const target = event.target.closest('button, a');
        if (!target) return;

        if (target.matches('.nav-item')) {
            switchView(target.dataset.view);
            return;
        }

        const activityItem = target.closest('.activity-item');
        if (activityItem) {
            activityItem.classList.toggle('open');
            return;
        }

        if (target.id === 'refresh-btn') {
            loadOverview();
            loadActivity();
            const view = state.currentView;
            if (view === 'sqs') loadSqs();
            if (view === 'sns') loadSns();
            if (view === 'dynamodb') loadDynamodb();
            if (view === 's3') loadS3();
            if (view === 'ses') loadSes();
            if (view === 'platform') loadPlatform();
            if (view === 'phase6') loadPhase6();
            if (view === 'deployment') loadDeployment();
            return;
        }

        if (target.id === 'top-journey-btn') {
            switchView('journey');
            return;
        }

        if (target.id === 'activity-clear') {
            clearActivity(target);
            return;
        }

        if (target.id === 'journey-clear') {
            $('#journey-content').classList.add('hidden');
            state.journey = null;
            return;
        }

        const action = target.dataset.action;
        if (!action) return;

        switch (action) {
            case 'open-service':
                switchView(target.dataset.serviceView);
                break;
            case 'refresh-overview':
                loadOverview();
                break;
            case 'redis-probe':
                redisProbe(target);
                break;
            case 'order-timeline':
                switchView('dynamodb').then(() => orderTimeline(target.dataset.orderId));
                break;
            case 'order-invoice':
                switchView('s3').then(() => orderInvoice(target.dataset.orderId));
                break;
            case 'sqs-probe':
                sqsProbe(false, target);
                break;
            case 'sqs-fail-probe':
                sqsProbe(true, target);
                break;
            case 'sqs-redrive':
                sqsRedrive(target);
                break;
            case 'poll-order':
                runWorker('/dev/dashboard/workers/order', 'Order worker poll', '#sqs-trace', target);
                break;
            case 'publish-outbox':
                runWorker('/dev/dashboard/workers/outbox', 'Outbox publish', '#sqs-trace', target);
                break;
            case 'refresh-sqs':
                loadSqs();
                break;
            case 'sns-probe':
                snsProbe(target);
                break;
            case 'poll-timeline':
                runWorker('/dev/dashboard/workers/timeline', 'Timeline worker poll', '#sns-trace', target);
                break;
            case 'poll-notification':
                runWorker('/dev/dashboard/workers/notification', 'Notification worker poll', '#sns-trace', target);
                break;
            case 'refresh-sns':
                loadSns();
                break;
            case 'refresh-dynamo':
                loadDynamodb();
                break;
            case 'dynamo-use-order':
                runDynamoTimelineQuery(target.dataset.orderId);
                break;
            case 's3-probe':
                runS3Probe(target);
                break;
            case 'refresh-s3':
                loadS3();
                break;
            case 'refresh-ses':
                loadSes();
                break;
            case 'platform-refresh':
                loadPlatform();
                break;
            case 'platform-secrets-probe':
                runPlatformProbe('/dev/probes/secrets', 'GET', target, 'Secrets Manager probe');
                break;
            case 'platform-parameters-probe':
                runPlatformProbe('/dev/probes/parameters', 'GET', target, 'SSM parameters probe');
                break;
            case 'platform-identity-probe':
                runPlatformProbe('/dev/probes/identity', 'GET', target, 'IAM / STS probe');
                break;
            case 'platform-kms-probe':
                runPlatformProbe('/dev/probes/kms', 'POST', target, 'KMS + SSE-KMS S3 probe');
                break;
            case 'phase6-refresh':
                loadPhase6();
                break;
            case 'phase6-expiry-trigger':
                triggerExpiry(target);
                break;
            case 'phase6-cloudwatch-probe':
                runCloudWatchProbe(target);
                break;
            case 'cognito-confirm':
                confirmCognitoUser(target);
                break;
            case 'cognito-token':
                getCognitoToken(target);
                break;
            case 'cognito-copy-token':
                navigator.clipboard.writeText($('#cognito-token-result').dataset.token || '')
                    .then(() => toast('Access token copied'))
                    .catch(() => toast('Could not copy token', 'error'));
                break;
            case 'deployment-refresh':
                loadDeployment();
                break;
            default:
                break;
        }
    });

    $('#dynamo-probe-form').addEventListener('submit', runDynamoProbe);
    $('#dynamo-query-form').addEventListener('submit', event => {
        event.preventDefault();
        runDynamoTimelineQuery();
    });
    $('#s3-invoice-form').addEventListener('submit', event => {
        event.preventDefault();
        const input = $('#s3-invoice-order');
        const orderId = input.value.trim();
        if (!orderId) {
            toast('Enter an order ID first', 'error');
            return;
        }
        createInvoice(orderId, $('#s3-invoice-result'));
    });
    $('#ses-probe-form').addEventListener('submit', sendSesProbe);
    $('#cognito-signup-form').addEventListener('submit', createCognitoUser);
    $('#journey-form').addEventListener('submit', runJourney);

    async function boot() {
        initializeTheme();
        await Promise.allSettled([loadOverview(), loadActivity()]);
        setInterval(() => {
            if (!document.hidden) {
                loadActivity();
                if (state.currentView === 'overview') loadOverview();
            }
        }, 3500);
    }

    boot();
})();
