import { useState, type FormEvent } from 'react';
import { useSession } from '../../Auth/Session';
import { api } from '../../lib/api';
import { useMutation, useResource } from '../../lib/useResource';
import { Empty, Feedback, LoadError, Loading, PageHeader, Pagination } from '../Utils/Screen';

export function MessagesPage() {
    const { subject, token } = useSession();
    const [page, setPage] = useState(0);
    const messages = useResource(JSON.stringify([subject, page]), signal => api.messages(false, page, token, signal));
    const mutation = useMutation();

    function submit(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        const form = event.currentTarget;
        const data = new FormData(form);
        const title = String(data.get('title')).trim();
        const question = String(data.get('question')).trim();
        if (!title || !question) {
            mutation.setError('Enter a subject and a message.');
            return;
        }
        void mutation.run(() => api.send({ title, question }, token), 'Your message was sent.', () => {
            form.reset();
            setPage(0);
            messages.refresh();
        });
    }

    return <section className="shell page">
        <PageHeader title="Messages" description="Contact the library and read its replies." />
        <div className="split-grid">
            <section className="surface form-panel" aria-labelledby="compose-title">
                <h2 id="compose-title">New message</h2>
                <Feedback error={mutation.error} notice={mutation.notice} />
                <form className="library-form" onSubmit={submit}>
                    <div><label className="form-label" htmlFor="message-title">Subject</label>
                        <input className="form-control" name="title" id="message-title" maxLength={45} required /></div>
                    <div><label className="form-label" htmlFor="message-question">Message</label>
                        <textarea className="form-control" name="question" id="message-question" maxLength={5000}
                            required rows={5} /></div>
                    <div><button className="btn btn-primary" type="submit" disabled={mutation.busy}>Send message</button></div>
                </form>
            </section>
            <section aria-labelledby="conversation-title">
                <h2 id="conversation-title">Your messages</h2>
                {messages.result.state === 'loading' && <Loading label="Loading your messages…" />}
                {messages.result.state === 'error' && <LoadError error={messages.result.error} retry={messages.refresh} />}
                {messages.result.state === 'ready' && <>
                    {messages.result.value.items.length ? <ul className="record-list">{messages.result.value.items.map(message =>
                        <li key={message.id} className="surface record">
                            <div className="section-heading"><h3>{message.title}</h3>
                                <span className="category">{message.closed ? 'Answered' : 'Open'}</span></div>
                            <p className="preserve-text">{message.question}</p>
                            {message.response && <div className="message-reply"><strong>Library reply</strong>
                                <p className="preserve-text compact">{message.response}</p></div>}
                        </li>)}</ul> : <Empty>You haven’t sent any messages.</Empty>}
                    <Pagination page={messages.result.value} change={setPage} />
                </>}
            </section>
        </div>
    </section>;
}
