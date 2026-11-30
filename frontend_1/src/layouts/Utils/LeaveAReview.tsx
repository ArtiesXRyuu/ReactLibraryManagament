import { useId, type FormEvent } from 'react';

export function LeaveAReview({ submitReview, busy }: {
    submitReview: (rating: number, text: string) => void;
    busy?: boolean;
}) {
    const id = useId();
    function submit(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        const values = new FormData(event.currentTarget);
        const rating = values.get('rating');
        if (rating !== null && rating !== '') submitReview(Number(rating), String(values.get('text') ?? '').trim());
    }
    return <form className="library-form" onSubmit={submit}>
        <div><label className="form-label" htmlFor={`${id}-rating`}>Rating out of 5</label>
            <select className="form-select" name="rating" id={`${id}-rating`} defaultValue="" required>
                <option value="" disabled>Select a rating</option>
                {[0, 1, 2, 3, 4, 5].map(rating => <option key={rating} value={rating}>{rating}</option>)}
            </select></div>
        <div><label className="form-label" htmlFor={`${id}-text`}>Private notes (optional)</label>
            <textarea className="form-control" rows={3} id={`${id}-text`} name="text" maxLength={4000} />
            <small className="muted">Only the rating is shown publicly.</small></div>
        <div><button className="btn btn-outline-secondary" type="submit" disabled={busy}>Submit rating</button></div>
    </form>;
}
