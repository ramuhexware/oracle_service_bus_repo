document.addEventListener('DOMContentLoaded', () => {
    // ─── STATE MANAGEMENT ────────────────────────────────────────────────────
    let currentProcessId = null;
    let isPlaying = false;
    let playInterval = null;
    let playSpeed = 1500; // ms per step
    let loadedLogs = [];
    let displayedLogCount = 0;
    
    // SVG Visual Steps Map
    const nodeSequence = [
        { node: 'node-client', line: 'CLIENT -> START', file: 'composite.xml', hlStart: 9, hlEnd: 12 },
        { node: 'node-bpel-receive', line: 'BPEL Activity \'<receive>\'', file: 'OrderOrchestration.bpel', hlStart: 63, hlEnd: 66 },
        { node: 'node-inv-proxy', line: 'Calling Partner Link \'InventoryService\' via OSB', file: 'composite.xml', hlStart: 34, hlEnd: 38 },
        { node: 'node-inv-soap', line: 'Legacy Inventory Service called', file: 'InventoryService.wsdl', hlStart: 41, hlEnd: 48 },
        { node: 'node-bpel-stock', line: 'Inventory verified', file: 'OrderOrchestration.bpel', hlStart: 85, hlEnd: 88 },
        { node: 'node-pmt-proxy', line: 'OSB Proxy Service \'PaymentProxy\' invoked', file: 'PaymentProxy.proxy', hlStart: 1, hlEnd: 24 },
        { node: 'node-pmt-xslt', line: 'Stage \'Transform\' - Running XSLT', file: 'PaymentPipeline.pipeline', hlStart: 18, hlEnd: 25 },
        { node: 'node-pmt-wsse', line: 'Stage \'SecurityPolicy\' - Enforcing WS-Policy', file: 'PaymentPipeline.pipeline', hlStart: 27, hlEnd: 38 },
        { node: 'node-pmt-route', line: 'OSB Route Node: Dynamic Routing matched', file: 'PaymentPipeline.pipeline', hlStart: 51, hlEnd: 86 },
        { node: 'node-pmt-soap', line: 'Legacy Payment Service called', file: 'PaymentService.wsdl', hlStart: 50, hlEnd: 60 },
        { node: 'node-bpel-auth', line: 'Payment authorized successfully', file: 'OrderOrchestration.bpel', hlStart: 110, hlEnd: 113 },
        { node: 'node-bpel-human', line: 'Creating User Approval Task', file: 'OrderOrchestration.bpel', hlStart: 117, hlEnd: 147 },
        { node: 'node-jms-queue', line: 'Publishing asynchronous order event', file: 'OrderOrchestration.bpel', hlStart: 150, hlEnd: 161 },
        { node: 'node-jms-listener', line: 'JMS Consumer Service', file: 'OrderOrchestration.bpel', hlStart: 159, hlEnd: 161 },
        { node: 'node-bpel-reply', line: 'BPEL Activity \'<reply>\': Formatting and sending reply', file: 'OrderOrchestration.bpel', hlStart: 163, hlEnd: 177 }
    ];

    // ─── TAB NAVIGATION ──────────────────────────────────────────────────────
    const navItems = document.querySelectorAll('.nav-item');
    const tabPanes = document.querySelectorAll('.tab-pane');

    navItems.forEach(item => {
        item.addEventListener('click', () => {
            const targetTab = item.getAttribute('data-tab');
            
            navItems.forEach(n => n.classList.remove('active'));
            tabPanes.forEach(p => p.classList.remove('active'));
            
            item.classList.add('active');
            document.getElementById(targetTab).classList.add('active');

            if (targetTab === 'explorer') {
                // Initialize explorer with composite.xml if none selected
                if (!document.querySelector('.tree-node.active')) {
                    loadXmlFile('composite.xml');
                }
            }
        });
    });

    // ─── CONCEPTS ACCORDION ──────────────────────────────────────────────────
    document.querySelectorAll('.accordion-header').forEach(header => {
        header.addEventListener('click', () => {
            const item = header.parentElement;
            const isOpen = item.classList.contains('active');
            
            // Close all
            document.querySelectorAll('.accordion-item').forEach(i => i.classList.remove('active'));
            
            if (!isOpen) {
                item.classList.add('active');
            }
        });
    });

    // ─── XML EXPLORER FILE LOADER ────────────────────────────────────────────
    const treeNodes = document.querySelectorAll('.tree-node');
    const editorElement = document.getElementById('xml-editor');
    const activeFileName = document.getElementById('active-file-name');

    treeNodes.forEach(node => {
        node.addEventListener('click', () => {
            treeNodes.forEach(n => n.classList.remove('active'));
            node.classList.add('active');
            const file = node.getAttribute('data-file');
            loadXmlFile(file);
        });
    });

    function loadXmlFile(fileName, highlightLineRange = null) {
        activeFileName.textContent = fileName;
        const code = xmlDefinitions[fileName] || '<!-- File Not Found -->';
        
        // Render with line numbers
        const lines = code.split('\n');
        let html = '';
        for (let i = 0; i < lines.length; i++) {
            const lineNum = i + 1;
            const isHighlighted = highlightLineRange && lineNum >= highlightLineRange.start && lineNum <= highlightLineRange.end;
            const highlightClass = isHighlighted ? 'highlight-line' : '';
            
            // Escape HTML tags to render XML properly
            const escapedLine = lines[i]
                .replace(/&/g, '&amp;')
                .replace(/</g, '&lt;')
                .replace(/>/g, '&gt;');

            html += `<span class="${highlightClass}" data-line="${lineNum}">${escapedLine}</span>\n`;
        }
        editorElement.innerHTML = html;
        
        // Scroll to highlighted section if present
        if (highlightLineRange) {
            const targetSpan = editorElement.querySelector(`[data-line="${highlightLineRange.start}"]`);
            if (targetSpan) {
                targetSpan.scrollIntoView({ behavior: 'smooth', block: 'center' });
            }
        }
    }

    // ─── SIMULATOR FLOW CONTROLLER ───────────────────────────────────────────
    const logConsole = document.getElementById('log-console');
    const pendingTaskAlert = document.getElementById('pending-task-alert');
    const taskOrderId = document.getElementById('task-order-id');
    const activemqCount = document.getElementById('activemq-count');

    // Submit Order Form
    document.getElementById('order-form').addEventListener('submit', async (e) => {
        e.preventDefault();
        
        // Get Form Values
        const requestData = {
            customerId: document.getElementById('cust-id').value,
            itemId: document.getElementById('item-id').value,
            quantity: parseInt(document.getElementById('qty').value),
            unitPrice: parseFloat(document.getElementById('price').value),
            cardNumber: document.getElementById('card-number').value,
            cardHolder: document.getElementById('card-holder').value,
            customerSegment: document.getElementById('segment').value
        };

        // Reset visualizer and console
        resetVisualizer();
        logConsole.innerHTML = '<div class="console-entry"><span class="timestamp">[SYSTEM]</span> Ready to process order.</div>';
        pendingTaskAlert.style.style = 'none';
        pendingTaskAlert.style.display = 'none';
        loadedLogs = [];
        displayedLogCount = 0;
        currentProcessId = null;

        try {
            const response = await fetch('/api/order/submit', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(requestData)
            });
            const data = await response.json();
            currentProcessId = data.orderId;
            
            // Start pulling logs
            isPlaying = true;
            pollLogs();
            playInterval = setInterval(pollLogs, playSpeed);
        } catch (error) {
            console.error('Failed to submit order:', error);
            logConsole.innerHTML += '<div class="console-entry error"><span class="timestamp">[SYSTEM]</span> Error: Connection to Java Simulator Backend failed. Ensure server is running.</div>';
        }
    });

    async function pollLogs() {
        if (!currentProcessId) return;

        try {
            const response = await fetch('/api/order/logs');
            const logs = await response.json();
            
            loadedLogs = logs;
            if (displayedLogCount < loadedLogs.length) {
                // Render next log entry
                renderLogEntry(loadedLogs[displayedLogCount]);
                displayedLogCount++;
            } else {
                // Checks if process has completed/hydrated
                clearInterval(playInterval);
                isPlaying = false;
                checkTaskStatus();
                updateQueueMonitor();
            }
        } catch (error) {
            console.error('Failed to fetch logs:', error);
            clearInterval(playInterval);
        }
    }

    function renderLogEntry(logEntry) {
        const div = document.createElement('div');
        div.className = `console-entry ${logEntry.source.replace(' ', '-')}`;
        
        let payloadBtn = '';
        if (logEntry.payload && logEntry.payload.trim().length > 0) {
            payloadBtn = `<button class="btn btn-secondary btn-payload" style="display:inline; width:auto; padding:2px 6px; font-size:10px; margin-left:8px;">View Payload</button>`;
        }

        div.innerHTML = `
            <span class="timestamp">[${logEntry.timestamp}]</span>
            <span class="source">${logEntry.source}</span>:
            <span class="message">${logEntry.message}</span>
            ${payloadBtn}
        `;

        if (payloadBtn) {
            div.querySelector('.btn-payload').addEventListener('click', () => {
                showPayloadModal(logEntry.source + ' Message Context Payload', logEntry.payload);
            });
        }

        logConsole.appendChild(div);
        logConsole.scrollTop = logConsole.scrollHeight;

        // Visual flowchart sync
        highlightSvgNode(logEntry.message);
    }

    function showPayloadModal(title, xmlContent) {
        const overlay = document.getElementById('payload-modal');
        const modalTitle = document.getElementById('modal-title');
        const modalBody = document.getElementById('modal-xml');

        modalTitle.textContent = title;
        
        // Escape HTML tags for rendering inside pre element
        modalBody.textContent = xmlContent;
        
        overlay.classList.add('active');
    }

    document.getElementById('modal-close').addEventListener('click', () => {
        document.getElementById('payload-modal').classList.remove('active');
    });

    // Match Log message keywords to SVG Node IDs and XML code coordinates
    function highlightSvgNode(logMessage) {
        // Reset active nodes
        document.querySelectorAll('.flow-node').forEach(node => {
            node.classList.remove('active');
        });
        document.querySelectorAll('.flow-line').forEach(line => {
            line.classList.remove('active');
        });

        // Find match in nodeSequence
        let matchedStep = null;
        for (let step of nodeSequence) {
            if (logMessage.toLowerCase().includes(step.line.toLowerCase()) || 
                logMessage.toLowerCase().includes(step.node.toLowerCase())) {
                matchedStep = step;
                break;
            }
        }

        if (matchedStep) {
            const svgNode = document.getElementById(matchedStep.node);
            if (svgNode) {
                svgNode.classList.add('active');
                
                // Add class in SVG
                svgNode.setAttribute('stroke-width', '3');
                
                // Make flow line leading to this node glow
                const lineId = matchedStep.node.replace('node-', 'line-');
                const svgLine = document.getElementById(lineId);
                if (svgLine) {
                    svgLine.classList.add('active');
                }
            }

            // Sync with XML Explorer (Auto highlight learning coordinates)
            document.getElementById('sync-xml-btn').onclick = () => {
                navItems.forEach(n => n.classList.remove('active'));
                tabPanes.forEach(p => p.classList.remove('active'));
                
                document.querySelector('[data-tab="explorer"]').classList.add('active');
                document.getElementById('explorer').classList.add('active');
                
                // Toggle active node tree
                treeNodes.forEach(n => {
                    n.classList.remove('active');
                    if (n.getAttribute('data-file') === matchedStep.file) {
                        n.classList.add('active');
                    }
                });

                loadXmlFile(matchedStep.file, { start: matchedStep.hlStart, end: matchedStep.hlEnd });
            };
        }
    }

    async function checkTaskStatus() {
        if (!currentProcessId) return;

        try {
            const response = await fetch('/api/order/tasks/pending');
            const tasks = await response.json();
            
            const isPending = tasks.some(t => t.orderId === currentProcessId);
            if (isPending) {
                taskOrderId.textContent = currentProcessId;
                pendingTaskAlert.style.display = 'block';
            }
        } catch (error) {
            console.error('Failed to get tasks:', error);
        }
    }

    // Approve/Reject Human Task
    document.getElementById('btn-approve-task').addEventListener('click', () => handleTaskAction('APPROVE'));
    document.getElementById('btn-reject-task').addEventListener('click', () => handleTaskAction('REJECT'));

    async function handleTaskAction(action) {
        if (!currentProcessId) return;

        try {
            pendingTaskAlert.style.display = 'none';
            const response = await fetch(`/api/order/tasks/action?orderId=${currentProcessId}&action=${action}`, {
                method: 'POST'
            });
            
            isPlaying = true;
            pollLogs();
            playInterval = setInterval(pollLogs, playSpeed);
        } catch (error) {
            console.error('Failed task action:', error);
        }
    }

    async function updateQueueMonitor() {
        try {
            // Simulated queue inspector since ActiveMQ REST is custom. 
            // In a real system, you query ActiveMQ queue size. 
            // Here, we increment on successfully completed orders to show active queue counts!
            const response = await fetch('/api/order/logs');
            const logs = await response.json();
            
            let messageCount = 0;
            logs.forEach(log => {
                if (log.source === 'JMS Consumer' && log.message.includes('consumed notification')) {
                    // Consumer read it, so count is 0
                } else if (log.source === 'JMS Broker' && log.message.includes('Broker received')) {
                    messageCount++;
                }
            });
            
            // Adjust message count based on deliveries
            const consumedCount = logs.filter(l => l.source === 'JMS Consumer').length;
            const remaining = Math.max(0, messageCount - consumedCount);
            
            activemqCount.textContent = remaining;
        } catch (e) {
            console.error(e);
        }
    }

    function resetVisualizer() {
        document.querySelectorAll('.flow-node').forEach(node => {
            node.classList.remove('active');
            node.setAttribute('stroke-width', '1');
        });
        document.querySelectorAll('.flow-line').forEach(line => {
            line.classList.remove('active');
        });
    }

    // ─── KNOWLEDGE TEST QUIZ ─────────────────────────────────────────────────
    const quizQuestions = [
        {
            q: "Which SOA Suite component is best suited for stateful, long-running business process orchestration?",
            options: ["Oracle Service Bus (OSB)", "BPEL Process Manager", "Oracle Business Rules (OBR)", "Enterprise Scheduler Service (ESS)"],
            correct: 1,
            exp: "BPEL is specifically designed for stateful orchestrations, human workflows, fault handling, and long-running business transactions."
        },
        {
            q: "What is the primary role of a Proxy Service in Oracle Service Bus (OSB)?",
            options: ["To execute background database updates", "To represent the outbound interface calling legacy systems", "To represent the inbound interface exposed to clients", "To manage human approval workflows"],
            correct: 2,
            exp: "Proxy Services are exposed inbound interfaces that accept messages from client applications or composites."
        },
        {
            q: "In BPEL, which activity is used to copy data from one variable to another?",
            options: ["&lt;invoke&gt;", "&lt;assign&gt;", "&lt;transform&gt;", "&lt;copyVar&gt;"],
            correct: 1,
            exp: "The &lt;assign&gt; activity, containing one or more &lt;copy&gt; operations, maps fields between variables."
        },
        {
            q: "Which OSB pipeline action is used to perform a synchronous message invocation to an external service?",
            options: ["Publish", "Route Node", "Service Callout", "Transport Header"],
            correct: 2,
            exp: "A Service Callout is used inside request/response pipelines to synchronously fetch data from other systems."
        },
        {
            q: "What component maps service references and wires them together in a SOA Composite?",
            options: ["composite.xml", "OrderOrchestration.bpel", "config.properties", "web.xml"],
            correct: 0,
            exp: "The composite.xml file defines the structure of a SOA composite, binding services, BPEL components, and reference adapters."
        }
    ];

    let currentQuestionIndex = 0;
    let quizScore = 0;
    const quizContainer = document.getElementById('quiz-body');

    function loadQuestion() {
        if (currentQuestionIndex >= quizQuestions.length) {
            quizContainer.innerHTML = `
                <div class="alert-box" style="background: rgba(16, 185, 129, 0.1); border-color: var(--success);">
                    <h3>Quiz Completed!</h3>
                    <p style="margin-top: 0.5rem;">You scored <strong>${quizScore}</strong> out of <strong>${quizQuestions.length}</strong>.</p>
                    <button class="btn" style="margin-top: 1rem; width: auto;" onclick="window.resetQuiz()">Restart Quiz</button>
                </div>
            `;
            return;
        }

        const q = quizQuestions[currentQuestionIndex];
        let optionsHtml = '';
        q.options.forEach((opt, idx) => {
            optionsHtml += `
                <div class="quiz-option" onclick="window.selectOption(${idx})">
                    <span style="font-weight: bold; width: 24px;">${String.fromCharCode(65 + idx)}.</span>
                    <span>${opt}</span>
                </div>
            `;
        });

        quizContainer.innerHTML = `
            <div class="quiz-question">Question ${currentQuestionIndex + 1} of ${quizQuestions.length}:<br>${q.q}</div>
            <div class="quiz-options">${optionsHtml}</div>
            <div id="quiz-feedback" style="margin-top: 1rem; font-size: 0.9rem; min-height: 40px;"></div>
        `;
    }

    window.selectOption = function(idx) {
        const q = quizQuestions[currentQuestionIndex];
        const options = document.querySelectorAll('.quiz-option');
        
        // Remove click handlers from all options
        options.forEach(opt => opt.removeAttribute('onclick'));

        if (idx === q.correct) {
            options[idx].classList.add('correct');
            quizScore++;
            document.getElementById('quiz-feedback').innerHTML = `
                <span style="color: var(--success); font-weight: bold;">✔ Correct!</span> ${q.exp}
            `;
        } else {
            options[idx].classList.add('incorrect');
            options[q.correct].classList.add('correct');
            document.getElementById('quiz-feedback').innerHTML = `
                <span style="color: var(--error); font-weight: bold;">✘ Incorrect.</span> ${q.exp}
            `;
        }

        // Add next button
        const nextBtn = document.createElement('button');
        nextBtn.className = 'btn';
        nextBtn.style = 'margin-top: 1rem; width: auto; display: block;';
        nextBtn.textContent = 'Next Question';
        nextBtn.onclick = () => {
            currentQuestionIndex++;
            loadQuestion();
        };
        document.getElementById('quiz-feedback').appendChild(nextBtn);
    };

    window.resetQuiz = function() {
        currentQuestionIndex = 0;
        quizScore = 0;
        loadQuestion();
    };

    loadQuestion();
});
