import { useId, useRef, useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useSession } from '../../Auth/Session';
import { ApiError, api } from '../../lib/api';
import { useMutation, useResource } from '../../lib/useResource';
import type Book from '../../models/BookModel';
import type Message from '../../models/MessageModel';
import { Empty, Feedback, LoadError, Loading, PageHeader, Pagination, categories } from '../Utils/Screen';

const MAX_COVER_BYTES = 1024 * 1024;
const COVER_TYPES = ['image/png', 'image/jpeg', 'image/gif'];

function readCover(file: File): Promise<string> {
    if (!COVER_TYPES.includes(file.type) || file.size > MAX_COVER_BYTES) {
        return Promise.reject(new Error('Choose a PNG, JPEG, or GIF cover no larger than 1 MiB.'));
    }
    return new Promise((resolve, reject) => {
        const reader = new FileReader();
        reader.onload = () => typeof reader.result === 'string' ? resolve(reader.result) : reject(new Error('The cover could not be read.'));
        reader.onerror = () => reject(new Error('The cover could not be read.'));
        reader.readAsDataURL(file);
    });
}

function AddBook() {
    const { token } = useSession();
    const mutation = useMutation();
    function submit(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        const form = event.currentTarget;
        const data = new FormData(form);
        const title = String(data.get('title')).trim();
        const author = String(data.get('author')).trim();
        const category = String(data.get('category')).trim();
        const description = String(data.get('description')).trim();
        const copies = Number(data.get('copies'));
        const cover = data.get('cover');
        if (!title || !author || !category || !description || !Number.isInteger(copies) || copies < 0 || copies > 2147483647) {
            mutation.setError('Enter the title, author, category, description, and a nonnegative number of copies.');
            return;
        }
        void mutation.run(async () => {
            const img = cover instanceof File && cover.size > 0 ? await readCover(cover) : undefined;
            await api.addBook({ title, author, category, description, copies, img }, token);
        }, 'Book added to the catalog.', () => form.reset());
    }

    return <section className="surface form-panel readable" aria-labelledby="add-title">
        <h2 id="add-title">Add a book</h2>
        <Feedback error={mutation.error} notice={mutation.notice} />
        <form className="library-form" onSubmit={submit}>
            <div className="field-grid">
                <div><label className="form-label" htmlFor="book-title">Title</label>
                    <input className="form-control" id="book-title" name="title" maxLength={45} required /></div>
                <div><label className="form-label" htmlFor="book-author">Author</label>
                    <input className="form-control" id="book-author" name="author" maxLength={45} required /></div>
                <div><label className="form-label" htmlFor="book-category">Category</label>
                    <select className="form-select" id="book-category" name="category" defaultValue="" required>
                        <option value="" disabled>Select a category</option>
                        {categories.map(([code, label]) => <option key={code} value={code}>{label}</option>)}
                    </select></div>
                <div><label className="form-label" htmlFor="book-copies">Total copies</label>
                    <input className="form-control" id="book-copies" name="copies" type="number"
                        min={0} max={2147483647} step={1} defaultValue={0} required /></div>
            </div>
            <div><label className="form-label" htmlFor="book-description">Description</label>
                <textarea className="form-control" id="book-description" name="description" maxLength={10000} rows={4} required /></div>
            <div><label className="form-label" htmlFor="book-cover">Cover (optional)</label>
                <input className="form-control" id="book-cover" name="cover" type="file" accept={COVER_TYPES.join(',')}
                    aria-describedby="book-cover-help" />
                <small className="muted" id="book-cover-help">PNG, JPEG, or GIF. Up to 1 MiB and 2048 pixels per side.</small></div>
            <div><button className="btn btn-primary" type="submit" disabled={mutation.busy}>Add book</button></div>
        </form>
    </section>;
}

function Inventory() {
    const { token } = useSession();
    const [page, setPage] = useState(0);
    const [selected, setSelected] = useState<Book>();
    const list = useResource(String(page), signal => api.books('', '', page, 10, signal));
    const mutation = useMutation();
    const dialog = useRef<HTMLDialogElement>(null);
    const cancel = useRef<HTMLButtonElement>(null);
    const trigger = useRef<HTMLButtonElement | null>(null);
    const heading = useRef<HTMLHeadingElement>(null);

    function stock(action: 'increase' | 'decrease' | 'delete', book: Book) {
        const notice = action === 'delete' ? 'Book removed.' : 'Inventory updated.';
        void mutation.run(async () => {
            try { await api.stock(action, book.id, token); }
            catch (error) {
                if (error instanceof ApiError && error.status === 409) {
                    throw new Error('The book or its inventory could not be changed. Check availability and active loans.');
                }
                throw error;
            }
        }, notice, () => {
            if (action === 'delete') {
                heading.current?.focus();
                if (list.result.state === 'ready' && list.result.value.items.length === 1 && page > 0) setPage(page - 1);
            }
            list.refresh();
        });
    }

    return <section aria-labelledby="inventory-label">
        <h2 id="inventory-label" ref={heading} tabIndex={-1}>Book inventory</h2>
        <Feedback error={mutation.error} notice={mutation.notice} />
        {list.result.state === 'loading' && <Loading label="Loading inventory…" />}
        {list.result.state === 'error' && <LoadError error={list.result.error} retry={list.refresh} />}
        {list.result.state === 'ready' && <>
            {list.result.value.items.length ? <ul className="record-list">{list.result.value.items.map(book =>
                <li className="surface record inventory-record" key={book.id}>
                    <div><h3><Link to={`/checkout/${book.id}`}>{book.title}</Link></h3>
                        <p className="compact muted">{book.copiesAvailable ?? 0} available · {book.copies ?? 0} total</p></div>
                    <div className="action-row">
                        <button className="btn btn-outline-secondary" type="button" disabled={mutation.busy || list.refreshing}
                            onClick={() => stock('increase', book)}>Add a copy</button>
                        <button className="btn btn-outline-secondary" type="button"
                            disabled={mutation.busy || list.refreshing || !book.copiesAvailable}
                            onClick={() => stock('decrease', book)}>Remove a copy</button>
                        <button className="btn btn-outline-danger" type="button"
                            disabled={mutation.busy || list.refreshing}
                            onClick={event => {
                                trigger.current = event.currentTarget;
                                setSelected(book);
                                dialog.current?.showModal();
                                cancel.current?.focus();
                            }}>Delete book</button>
                    </div>
                </li>)}</ul> : <Empty>The catalog is empty.</Empty>}
            <Pagination page={list.result.value} change={setPage} />
        </>}
        <dialog className="confirm-dialog" aria-labelledby="delete-title" aria-describedby="delete-description" ref={dialog}
            onClose={() => { setSelected(undefined); trigger.current?.focus(); }}>
            <h2 id="delete-title">Delete book?</h2>
            <p id="delete-description">{selected?.title} will be removed from the catalog.</p>
            <div className="action-row">
                <button className="btn btn-outline-secondary" type="button" ref={cancel} onClick={() => dialog.current?.close()}>Cancel</button>
                <button className="btn btn-danger" type="button" onClick={() => {
                    dialog.current?.close();
                    if (selected) stock('delete', selected);
                }}>Delete permanently</button>
            </div>
        </dialog>
    </section>;
}

function ReplyForm({ message, busy, answer }: { message: Message; busy: boolean; answer: (id: number, text: string) => void }) {
    const id = useId();
    function submit(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        const data = new FormData(event.currentTarget);
        answer(message.id, String(data.get('response')).trim());
    }
    return <li className="surface record">
        <h3>{message.title}</h3>
        <p className="preserve-text">{message.question}</p>
        <form className="library-form" onSubmit={submit}>
            <div><label className="form-label" htmlFor={id}>Reply</label>
                <textarea className="form-control" name="response" id={id} maxLength={5000} rows={3} required /></div>
            <div><button className="btn btn-primary" type="submit" disabled={busy}>Send reply and close</button></div>
        </form>
    </li>;
}

function MessageQueue() {
    const { token, subject } = useSession();
    const [page, setPage] = useState(0);
    const list = useResource(JSON.stringify([subject, page]), signal => api.messages(true, page, token, signal));
    const mutation = useMutation();
    const heading = useRef<HTMLHeadingElement>(null);
    function answer(id: number, response: string) {
        if (!response) {
            mutation.setError('Enter a reply before sending.');
            return;
        }
        void mutation.run(() => api.answer({ id, response }, token), 'Reply sent and message closed.', () => {
            heading.current?.focus();
            if (list.result.state === 'ready' && list.result.value.items.length === 1 && page > 0) setPage(page - 1);
            list.refresh();
        });
    }

    return <section aria-labelledby="queue-heading">
        <h2 id="queue-heading" ref={heading} tabIndex={-1}>Open messages</h2>
        <Feedback error={mutation.error} notice={mutation.notice} />
        {list.result.state === 'loading' && <Loading label="Loading open messages…" />}
        {list.result.state === 'error' && <LoadError error={list.result.error} retry={list.refresh} />}
        {list.result.state === 'ready' && <>
            {list.result.value.items.length ? <ul className="record-list">{list.result.value.items.map(message =>
                <ReplyForm message={message} busy={mutation.busy || list.refreshing} answer={answer} key={message.id} />)}</ul>
                : <Empty>There are no open messages.</Empty>}
            <Pagination page={list.result.value} change={setPage} />
        </>}
    </section>;
}

export function ManageLibraryPage() {
    const [query] = useSearchParams();
    const raw = query.get('view');
    const view = raw === 'inventory' || raw === 'queue' ? raw : 'add';
    return <section className="shell page">
        <PageHeader title="Library administration" description="Manage the catalog, inventory, and reader inquiries." />
        <nav className="section-nav" aria-label="Administration views">
            <Link to="/admin" aria-current={view === 'add' ? 'page' : undefined}>Add book</Link>
            <Link to="/admin?view=inventory" aria-current={view === 'inventory' ? 'page' : undefined}>Inventory</Link>
            <Link to="/admin?view=queue" aria-current={view === 'queue' ? 'page' : undefined}>Message queue</Link>
        </nav>
        {view === 'add' ? <AddBook /> : view === 'inventory' ? <Inventory /> : <MessageQueue />}
    </section>;
}
